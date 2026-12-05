package banghak.stock.learning

import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.engine.adapter.out.massive.MassiveDividendAdapter
import banghak.stock.engine.adapter.out.massive.MassiveDividendClient
import banghak.stock.engine.adapter.out.massive.MassiveGateway
import banghak.stock.shared.config.HttpProperties
import banghak.stock.shared.config.OkHttpConfig
import banghak.stock.shared.config.RetrofitFactory
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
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
 * Massive(구 Polygon.io) 학습 테스트(읽기 전용, 무료 등급).
 * 무료 등급은 분당 5회라 호출 사이를 13초씩 띄우고, 마지막에 한도를 넘겼을 때의 응답을 한 번 확인함.
 * 경로는 공식 문서(massive.com/docs)의 엔드포인트 쪽에 적힌 그대로임.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class MassiveLearningTest : LearningTestSupport() {
    private val mapper = ObjectMapper()
    private val notes = LearningNotes("massive")
    private lateinit var client: OkHttpClient
    private lateinit var apiKey: String

    @BeforeAll
    fun prepare() {
        apiKey = requireSecret("MASSIVE_API_KEY")
        client = httpClient()
        notes.reset()
    }

    @Test
    @Order(1)
    @DisplayName("무료 등급에서 쓰려는 엔드포인트가 열려 있는지와 응답 필드를 기록함")
    fun endpoints() {
        val replies = PROBES.associate { (label, path) ->
            Thread.sleep(PACED_GAP_MILLIS)
            val reply = get(path)
            val results = reply.body.path("results")
            val first = if (results.isArray) results.firstOrNull() else results
            notes.finding(
                "$label [$path]: HTTP ${reply.status}, 최상위 ${reply.body.fieldNames().asSequence().toList()}, " +
                    "배열 응답 ${reply.body.isArray}(${reply.body.size()}), 결과 ${if (results.isArray) results.size() else 1}, 필드 ${first?.fieldNames()?.asSequence()?.toList()}"
            )
            if (reply.status != 200) notes.finding("$label 오류 본문: ${reply.body}")
            if (label !in NO_FIXTURE) notes.saveFixture("$label.json", pretty(trimmed(reply.body)))
            label to reply
        }
        notes.finding("배당 첫 행: ${replies.getValue("dividends").body.path("results").firstOrNull()}")
        notes.finding(
            "종목 개요 일부: ${replies.getValue("ticker_overview").body.path("results").let { r -> listOf("cik", "sic_code", "sic_description", "list_date", "primary_exchange", "share_class_shares_outstanding", "weighted_shares_outstanding", "market_cap").associateWith { r.path(it).asText() } }}"
        )
        notes.finding("한도 관련 응답 헤더: ${replies.getValue("dividends").limitHeaders.ifEmpty { "없음" }}")

        assertThat(replies.getValue("ticker_overview").status).isEqualTo(200)
    }

    @Test
    @Order(2)
    @DisplayName("분당 5회를 넘기면 어떤 상태 코드와 헤더가 오는지 기록함")
    fun rateLimit() {
        Thread.sleep(WINDOW_MILLIS)
        val statuses = mutableListOf<Int>()
        repeat(BURST) {
            val reply = get("/v1/marketstatus/now")
            statuses += reply.status
            if (reply.status != 200 && statuses.count { it != 200 } == 1) {
                notes.finding(
                    "한도 초과 응답: HTTP ${reply.status}, 본문 ${reply.body}, 헤더 ${reply.limitHeaders}"
                )
            }
        }
        notes.finding("연속 ${BURST}회 호출의 상태 코드: $statuses")

        assertThat(statuses.first()).isEqualTo(200)
    }

    @Test
    @Order(3)
    @DisplayName("제품의 배당 어댑터가 실제 배당 내역을 배당락일이 늦은 것부터 읽고, 분기배당과 월배당 종목의 구분을 기록함")
    fun productionAdapterReadsDividends() {
        Thread.sleep(WINDOW_MILLIS)
        val massiveKey = apiKey
        val adapter =
            MassiveDividendAdapter(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties()))
                    .create("$BASE/".toHttpUrl())
                    .create(MassiveDividendClient::class.java),
                MassiveGateway(
                    object : SecretReader {
                        override fun read(key: SecretKey) = SecretValue.of(massiveKey)
                    }
                ),
            )
        listOf("AAPL", "O", "GOOGL").forEach { ticker ->
            val decisions = adapter.decisions(Symbol(Market.US, ticker))
            notes.finding(
                "제품 배당 어댑터[$ticker]: ${decisions.size}건, 구분 ${decisions.groupingBy { it.kind }.eachCount()}, " +
                    "기간 ${decisions.lastOrNull()?.recordDate}~${decisions.firstOrNull()?.recordDate}"
            )
            decisions.take(3).forEach {
                notes.finding(
                    "  기준일 ${it.recordDate} 배당락 ${it.exDate} 지급 ${it.payableOn} 금액 ${it.commonPerShare?.amount} ${it.kind}"
                )
            }
            assertThat(decisions.mapNotNull { it.exDate })
                .isSortedAccordingTo(Comparator.reverseOrder())
        }
    }

    @Test
    @Order(4)
    @DisplayName("공매도 잔고는 정렬을 주면 결제일이 늦은 것부터 오고, 유동 주식은 기준일과 주식 수를 줌")
    fun shortInterestNewestFirst() {
        Thread.sleep(PACED_GAP_MILLIS)
        val newest = get("/stocks/v1/short-interest?ticker=NVDA&sort=settlement_date.desc&limit=3")
        val dates = newest.body.path("results").map { it.path("settlement_date").asText() }
        notes.finding("공매도 잔고 최신순[NVDA]: HTTP ${newest.status}, 결제일 $dates")
        notes.finding("공매도 잔고 첫 행: ${newest.body.path("results").firstOrNull()}")
        notes.saveFixture("short_interest_newest.json", pretty(trimmed(newest.body)))
        Thread.sleep(PACED_GAP_MILLIS)
        val float = get("/stocks/vX/float?ticker=NVDA")
        notes.finding("유동 주식[NVDA]: HTTP ${float.status}, ${float.body.path("results")}")

        assertThat(newest.status).isEqualTo(200)
        assertThat(dates).hasSize(3).isSortedAccordingTo(Comparator.reverseOrder())
        assertThat(float.body.path("results").first().path("free_float").isNumber).isTrue()
    }

    private fun get(path: String): Reply {
        val request =
            Request.Builder().url(BASE + path).header("Authorization", "Bearer $apiKey").build()
        client.newCall(request).execute().use { response ->
            val body =
                runCatching { mapper.readTree(response.body.string()) }.getOrNull()
                    ?: mapper.createObjectNode()
            val limits =
                response.headers.names().filter { name ->
                    LIMIT_HINTS.any { name.contains(it, ignoreCase = true) }
                }
            return Reply(response.code, body, limits.map { "$it=${response.header(it)}" })
        }
    }

    // next_url에는 이어 받기 토큰이 실리므로 표본에서 뺌
    private fun trimmed(body: JsonNode): JsonNode {
        if (body !is ObjectNode) return mapper.createArrayNode().addAll(body.take(FIXTURE_ROWS))
        val copy = body.deepCopy()
        copy.remove("next_url")
        copy.remove("request_id")
        if (body.path("results").isArray)
            copy.putArray("results").addAll(body.path("results").take(FIXTURE_ROWS))
        return copy
    }

    private fun pretty(body: JsonNode): String =
        mapper.writerWithDefaultPrettyPrinter().writeValueAsString(body)

    private class Reply(val status: Int, val body: JsonNode, val limitHeaders: List<String>)

    companion object {
        private const val BASE = "https://api.massive.com"
        private const val PACED_GAP_MILLIS = 13_000L
        private const val WINDOW_MILLIS = 61_000L
        private const val BURST = 7
        private const val FIXTURE_ROWS = 3
        private val LIMIT_HINTS = listOf("rate", "limit", "retry", "quota")

        // 뉴스 요약은 재배포 조건을 확인하기 전이라 표본으로 남기지 않음
        private val NO_FIXTURE = setOf("news")
        private val PROBES =
            listOf(
                "ticker_overview" to "/v3/reference/tickers/AAPL",
                "dividends" to "/stocks/v1/dividends?ticker=AAPL&limit=10",
                "dividends_deprecated" to "/v3/reference/dividends?ticker=AAPL&limit=10",
                "related_companies" to "/v1/related-companies/AAPL",
                "news" to "/v2/reference/news?ticker=AAPL&limit=5",
                "daily_bars" to
                    "/v2/aggs/ticker/AAPL/range/1/day/2026-11-02/2026-11-13?adjusted=true",
                "splits" to "/stocks/v1/splits?ticker=NVDA&limit=10",
                "short_interest" to "/stocks/v1/short-interest?ticker=AAPL&limit=5",
                "short_volume" to "/stocks/v1/short-volume?ticker=AAPL&limit=5",
                "float" to "/stocks/vX/float?ticker=AAPL",
                "market_status" to "/v1/marketstatus/now",
                "market_holidays" to "/v1/marketstatus/upcoming",
                "ipos" to "/vX/reference/ipos?limit=5",
            )
    }
}
