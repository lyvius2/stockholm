package banghak.stock.learning

import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.engine.adapter.out.odcloud.OdcloudNpsCatalogClient
import banghak.stock.engine.adapter.out.odcloud.OdcloudNpsDataClient
import banghak.stock.engine.adapter.out.odcloud.OdcloudPensionHoldingsAdapter
import banghak.stock.shared.config.HttpProperties
import banghak.stock.shared.config.OkHttpConfig
import banghak.stock.shared.config.RetrofitFactory
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Instant
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder

/**
 * 공공데이터포털 국민연금 해외주식 투자정보 학습 테스트(읽기 전용).
 * 연도마다 엔드포인트와 열 이름·타입이 조금씩 달라, 키 없이 읽히는 Swagger 문서에서 목록을 얻어 연도별 모양을 기록함.
 * 키가 쿼리에 실리므로 요청 주소는 어디에도 기록하지 않음.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class OdcloudLearningTest : LearningTestSupport() {
    private val mapper = ObjectMapper()
    private val notes = LearningNotes("odcloud")
    private lateinit var client: OkHttpClient
    private lateinit var serviceKey: String
    private lateinit var datasets: Map<String, String>

    @BeforeAll
    fun prepare() {
        serviceKey = decoded(requireSecret("ODCLOUD_API_KEY"))
        client = httpClient()
        notes.reset()
        datasets = catalog()
    }

    @Test
    @Order(1)
    @DisplayName("Swagger 문서는 키 없이 읽히고 연도별 데이터셋 목록을 줌")
    fun catalogIsPublic() {
        datasets.forEach { (path, summary) -> notes.finding("데이터셋 $summary: $path") }

        assertThat(datasets).isNotEmpty()
    }

    @Test
    @Order(2)
    @DisplayName("연도별 데이터셋의 행 수와 열 이름·타입을 기록함")
    fun columnsPerYear() {
        datasets.forEach { (path, summary) ->
            val page = page(path, perPage = FIXTURE_ROWS)
            val first = page.body.path("data").firstOrNull()
            notes.finding(
                "$summary: HTTP ${page.status}, totalCount ${page.body.path("totalCount").asText()}, 최상위 ${page.body.fieldNames().asSequence().toList()}, " +
                    "열 ${first?.properties()?.map { "${it.key}:${it.value.nodeType}" }?.toList()}"
            )
            notes.finding("$summary 첫 행: $first")
            notes.saveFixture(
                "${fixtureNameOf(summary)}.json",
                mapper.writerWithDefaultPrettyPrinter().writeValueAsString(page.body),
            )
        }

        assertThat(page(datasets.keys.last(), perPage = 1).status).isEqualTo(200)
    }

    @Test
    @Order(3)
    @DisplayName("한 쪽에 받을 수 있는 행 수의 상한과 인증 헤더 형식을 기록함")
    fun pageSizeAndHeaderAuth() {
        val latest = datasets.keys.last()
        val big = page(latest, perPage = 10_000)
        notes.finding(
            "perPage=10000: HTTP ${big.status}, currentCount ${big.body.path("currentCount").asText()}, perPage ${big.body.path("perPage").asText()}, totalCount ${big.body.path("totalCount").asText()}"
        )
        listOf("Infuser $serviceKey", serviceKey).forEachIndexed { index, value ->
            val reply =
                send(
                    urlOf(latest, 1).build().let {
                        Request.Builder().url(it).header("Authorization", value)
                    }
                )
            notes.finding(
                "Authorization 헤더(${if (index == 0) "Infuser 접두" else "접두 없음"}): HTTP ${reply.status}"
            )
        }
        val anonymous = send(Request.Builder().url(urlOf(latest, 1).build()))
        notes.finding("키 없이: HTTP ${anonymous.status}, 본문 ${anonymous.body}")

        assertThat(big.status).isEqualTo(200)
    }

    @Test
    @Order(20)
    @DisplayName("제품의 연간 보유 어댑터가 실제 API 문서와 최신 데이터셋을 읽어 종목을 평가액 순으로 돌려줌")
    fun productionAdapterReadsAnnualHoldings() {
        val factory = RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties()))
        val adapter =
            OdcloudPensionHoldingsAdapter(
                factory
                    .create("https://infuser.odcloud.kr/".toHttpUrl())
                    .create(OdcloudNpsCatalogClient::class.java),
                factory
                    .create("https://api.odcloud.kr/".toHttpUrl())
                    .create(OdcloudNpsDataClient::class.java),
                object : SecretReader {
                    override fun read(key: SecretKey) = SecretValue.of(serviceKey)
                },
                Clock.systemUTC(),
            )

        val catalog = adapter.catalog().sortedBy { it.asOf }
        val latest = adapter.fetch(catalog.last(), Instant.now())

        notes.finding("제품 연간 어댑터: 자료 ${catalog.size}건, 기준일 ${catalog.map { it.asOf }}")
        notes.finding(
            "제품 연간 어댑터 최신(${latest.dataset.asOf}): ${latest.holdings.size}종목, 총 평가액 ${latest.totalValuation?.amount?.toPlainString()}원, 상위 ${latest.holdings.take(3).map { "${it.companyName}/${it.valuation.amount.toPlainString()}/${it.weight?.ratio}/${it.stake?.ratio}" }}"
        )
        assertThat(catalog.size).isGreaterThanOrEqualTo(9)
        assertThat(latest.holdings.map { it.rank }).isSorted().doesNotHaveDuplicates()
        assertThat(latest.holdings.size).isGreaterThan(3_000)
    }

    private fun catalog(): Map<String, String> {
        val swagger = send(Request.Builder().url(SWAGGER)).body
        return swagger
            .path("paths")
            .properties()
            .associate { it.key to it.value.path("get").path("summary").asText() }
            .toList()
            .sortedBy { (_, summary) -> fixtureNameOf(summary) }
            .toMap()
    }

    // 요약 끝의 등록일(없으면 2017년 말 자료)로 이름을 지어 연도순으로 늘어놓음
    private fun fixtureNameOf(summary: String): String =
        REGISTERED.find(summary)?.groupValues?.get(1) ?: FIRST_DATASET

    private fun page(path: String, perPage: Int): Reply =
        send(
            Request.Builder()
                .url(urlOf(path, perPage).addQueryParameter("serviceKey", serviceKey).build())
        )

    private fun urlOf(path: String, perPage: Int) =
        "$BASE$path"
            .toHttpUrl()
            .newBuilder()
            .addQueryParameter("page", "1")
            .addQueryParameter("perPage", perPage.toString())

    private fun send(request: Request.Builder): Reply {
        Thread.sleep(CALL_GAP_MILLIS)
        client.newCall(request.build()).execute().use { response ->
            val body =
                runCatching { mapper.readTree(response.body.string()) }.getOrNull()
                    ?: mapper.createObjectNode()
            return Reply(response.code, body)
        }
    }

    // 포털의 Encoding 키(퍼센트 표기)가 들어오면 풀어서 씀.
    // `+`는 공백으로 바뀌지 않게 먼저 퍼센트 표기로 바꿈
    private fun decoded(key: String): String =
        if (PERCENT_ENCODED.containsMatchIn(key))
            URLDecoder.decode(key.replace("+", "%2B"), StandardCharsets.UTF_8)
        else key

    private class Reply(val status: Int, val body: JsonNode)

    companion object {
        private const val SWAGGER = "https://infuser.odcloud.kr/oas/docs?namespace=3070517/v1"
        private const val BASE = "https://api.odcloud.kr/api"
        private const val CALL_GAP_MILLIS = 400L
        private const val FIXTURE_ROWS = 3
        private const val FIRST_DATASET = "20181214"
        private val REGISTERED = Regex("_(\\d{8})$")
        private val PERCENT_ENCODED = Regex("%[0-9A-Fa-f]{2}")
    }
}
