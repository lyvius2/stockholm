package banghak.stock.learning

import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.market.KrxBoard
import banghak.stock.core.domain.market.KrxIndexFamily
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.engine.adapter.out.krx.KrxDailyAdapter
import banghak.stock.engine.adapter.out.krx.KrxDailyTradeClient
import banghak.stock.engine.adapter.out.krx.KrxProperties
import banghak.stock.shared.config.HttpProperties
import banghak.stock.shared.config.OkHttpConfig
import banghak.stock.shared.config.RetrofitFactory
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder

/**
 * KRX Open API 학습 테스트(읽기 전용, 일별 확정치 여덟 서비스).
 * 명세서로는 알 수 없던 것을 실제 응답으로 확인함: 전송 방식(JSON POST·GET 쿼리), 숫자의 쉼표, 종목코드 형식, 휴장일 응답, 전일 자료가 열리는 시각,
 * 관리종목을 나타내는 소속부 표현.
 * 확인한 사실은 build/learning/krx/findings.txt에 한 줄씩 남기고, 응답은 몇 행만 잘라 WireMock 픽스처로 저장함.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class KrxLearningTest : LearningTestSupport() {
    private val base = "https://data-dbg.krx.co.kr/svc/apis"
    private val mapper = ObjectMapper()
    private lateinit var client: OkHttpClient
    private lateinit var authKey: String

    @BeforeAll
    fun prepare() {
        authKey = requireSecret("KRX_API_KEY")
        client = httpClient()
        Files.createDirectories(rawDir())
        Files.deleteIfExists(findingsFile())
    }

    @Test
    @Order(1)
    @DisplayName("전송 방식: JSON 본문 POST와 GET 쿼리 중 어느 쪽이 자료를 주는지 기록하고, 적어도 한쪽은 됨")
    fun transport() {
        val posted = post(KOSPI_DAILY, PROBE_DAY)
        val queried = get(KOSPI_DAILY, PROBE_DAY)
        finding("전송 JSON POST: HTTP ${posted.status}, 행 ${posted.rows.size()}")
        finding("전송 GET 쿼리: HTTP ${queried.status}, 행 ${queried.rows.size()}")
        finding("응답 헤더 중 한도 관련: ${posted.limitHeaders.ifEmpty { "없음" }}")

        assertThat(posted.rows.size() + queried.rows.size()).isPositive()
    }

    @Test
    @Order(2)
    @DisplayName("여덟 서비스가 명세서의 필드 이름으로 응답하고 값은 모두 문자열임")
    fun fieldsOfEveryService() {
        for ((service, fields) in EXPECTED_FIELDS) {
            val rows = fetch(service, PROBE_DAY).rows
            assertThat(rows.size()).describedAs("$service 행 수").isPositive()
            val first = rows.first()
            val actual = first.fieldNames().asSequence().toSet()
            finding("$service: 행 ${rows.size()}, 필드 ${actual.sorted()}")
            assertThat(actual).describedAs("$service 필드").containsAll(fields)
            assertThat(rows.all { row -> row.all { it.isTextual } })
                .describedAs("$service 값은 모두 문자열")
                .isTrue()
            finding("$service: 쉼표 숫자 ${hasComma(rows)}, 결측 표기 ${missingMarkers(rows)}")
            saveFixture(service, rows)
        }
    }

    @Test
    @Order(3)
    @DisplayName("일별매매정보의 종목코드가 6자리 단축코드인지 표준코드인지 기록함")
    fun issueCodeShape() {
        val daily = fetch(KOSPI_DAILY, PROBE_DAY).rows
        val lengths = daily.groupingBy { it.path("ISU_CD").asText().length }.eachCount()
        finding("일별매매 ISU_CD 길이 분포: $lengths, 예 ${daily.first().path("ISU_CD").asText()}")
        val issues = fetch(KOSPI_ISSUES, PROBE_DAY).rows.first()
        finding(
            "종목기본정보 예: ISU_CD=${issues.path("ISU_CD").asText()}, " +
                "ISU_SRT_CD=${issues.path("ISU_SRT_CD").asText()}, LIST_DD=${issues.path("LIST_DD").asText()}"
        )

        assertThat(lengths.keys).isNotEmpty()
    }

    @Test
    @Order(4)
    @DisplayName("휴장일(2025-01-01)을 물으면 무엇이 오는지 기록함")
    fun holiday() {
        val reply = fetch(KOSPI_DAILY, HOLIDAY)
        finding("휴장일 $HOLIDAY: HTTP ${reply.status}, 행 ${reply.rows.size()}")

        assertThat(reply.status).isEqualTo(200)
    }

    @Test
    @Order(5)
    @DisplayName("오늘부터 거슬러 올라가 자료가 있는 가장 최근 기준일을 찾아, 전일 자료가 열리는 시각의 단서를 남김")
    fun latestAvailableDay() {
        val now = ZonedDateTime.now(SEOUL)
        val latest =
            (0L..LOOKBACK_DAYS)
                .map { now.toLocalDate().minusDays(it) }
                .firstOrNull { fetch(KOSPI_DAILY, it.format(BAS_DD)).rows.size() > 0 }
        finding(
            "조회 시각 ${now.toLocalDateTime()} KST 기준 가장 최근 자료: ${latest ?: "최근 ${LOOKBACK_DAYS}일 안에 없음"}"
        )

        assertThat(latest).isNotNull()
    }

    @Test
    @Order(6)
    @DisplayName("소속부(SECT_TP_NM) 값의 종류와 건수를 유가증권·코스닥 각각 기록함(관리종목 표현 확인)")
    fun sectionNames() {
        val today = latestDay()
        for (service in listOf(KOSPI_ISSUES, KOSDAQ_ISSUES, KOSPI_DAILY, KOSDAQ_DAILY)) {
            val rows = fetch(service, today).rows
            val sections = rows.groupingBy { it.path("SECT_TP_NM").asText() }.eachCount()
            finding("$service($today) 소속부: $sections")
            if (service.endsWith("isu_base_info")) {
                finding(
                    "$service 증권구분: ${rows.groupingBy { it.path("SECUGRP_NM").asText() }.eachCount()}"
                )
                finding(
                    "$service 주식종류: ${rows.groupingBy { it.path("KIND_STKCERT_TP_NM").asText() }.eachCount()}"
                )
            }
            assertThat(rows.size()).describedAs("$service 행 수").isPositive()
        }
    }

    private fun latestDay(): String {
        val today = LocalDate.now(SEOUL)
        return (0L..LOOKBACK_DAYS)
            .map { today.minusDays(it).format(BAS_DD) }
            .firstOrNull { fetch(KOSPI_DAILY, it).rows.size() > 0 } ?: PROBE_DAY
    }

    private data class Reply(val status: Int, val rows: JsonNode, val limitHeaders: List<String>)

    @Test
    @Order(7)
    @DisplayName("제품의 일별 어댑터가 실제 하루치 주식·ETF·지수를 숫자로 읽음")
    fun productionAdapterReadsRealDay() {
        val retrofit =
            RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties()))
                .create("https://data-dbg.krx.co.kr/".toHttpUrl())
        val adapter =
            KrxDailyAdapter(
                retrofit.create(KrxDailyTradeClient::class.java),
                object : SecretReader {
                    override fun read(key: SecretKey) = SecretValue.of(authKey)
                },
                KrxProperties(),
            )
        val day = LocalDate.parse(PROBE_DAY, BAS_DD)

        val stocks = KrxBoard.entries.flatMap { adapter.stocks(it, day) }
        val etfs = adapter.etfs(day)
        val indexes = KrxIndexFamily.entries.flatMap { adapter.indexes(it, day) }

        finding(
            "제품 어댑터($day): 주식 ${stocks.size}(종가 있음 ${stocks.count { it.close != null }}), ETF ${etfs.size}(NAV 있음 ${etfs.count { it.nav != null }}), 지수 ${indexes.size}(종가 있음 ${indexes.count { it.close != null }})"
        )
        finding("제품 어댑터 삼성전자: ${stocks.firstOrNull { it.code == "005930" }}")
        assertThat(stocks.first { it.code == "005930" }.close).isNotNull()
        assertThat(etfs).isNotEmpty()
        assertThat(indexes).isNotEmpty()
    }

    // 첫 테스트에서 POST가 되는지 확인하므로 나머지는 POST를 먼저 쓰고, 비면 GET으로 다시 물음
    private fun fetch(service: String, basDd: String): Reply {
        val posted = post(service, basDd)
        return if (posted.rows.size() > 0) posted else get(service, basDd)
    }

    private fun post(service: String, basDd: String): Reply =
        call(
            Request.Builder()
                .url("$base/$service")
                .post("""{"basDd":"$basDd"}""".toRequestBody("application/json".toMediaType()))
        )

    private fun get(service: String, basDd: String): Reply =
        call(Request.Builder().url("$base/$service?basDd=$basDd").get())

    private fun call(builder: Request.Builder): Reply {
        // KRX 한도가 공개돼 있지 않아 초당 한 번을 넘지 않게 함
        Thread.sleep(CALL_GAP_MILLIS)
        client.newCall(builder.header("AUTH_KEY", authKey).build()).execute().use { response ->
            val text = response.body.string()
            val json = runCatching { mapper.readTree(text) }.getOrNull()
            val limits =
                response.headers.names().filter { name ->
                    LIMIT_HEADER_HINTS.any { name.contains(it, ignoreCase = true) }
                }
            return Reply(
                response.code,
                json?.path("OutBlock_1") ?: mapper.createArrayNode(),
                limits.map { "$it=${response.header(it)}" },
            )
        }
    }

    private fun hasComma(rows: JsonNode): Boolean = rows.any { row ->
        row.any { NUMBER_WITH_COMMA.matches(it.asText()) }
    }

    private fun missingMarkers(rows: JsonNode): Set<String> =
        rows
            .flatMap { row -> row.map { it.asText() } }
            .filter { it in MISSING_CANDIDATES }
            .map { "\"$it\"" }
            .toSet()

    private fun finding(line: String) {
        Files.writeString(
            findingsFile(),
            line + "\n",
            StandardOpenOption.CREATE,
            StandardOpenOption.APPEND,
        )
    }

    // 커밋된 픽스처가 실행마다 바뀌지 않게 파일이 없을 때만 저장함.
    private fun saveFixture(service: String, rows: JsonNode) {
        val dir = Path.of("src/test/resources/wiremock/krx")
        Files.createDirectories(dir)
        val target = dir.resolve(service.substringAfter('/') + ".json")
        if (Files.exists(target)) return
        val sample = mapper.createObjectNode()
        sample.putArray("OutBlock_1").addAll(rows.take(FIXTURE_ROWS))
        Files.writeString(
            target,
            mapper.writerWithDefaultPrettyPrinter().writeValueAsString(sample),
        )
    }

    private fun rawDir(): Path = Path.of("build/learning/krx")

    private fun findingsFile(): Path = rawDir().resolve("findings.txt")

    companion object {
        private const val KOSPI_DAILY = "sto/stk_bydd_trd"
        private const val KOSDAQ_DAILY = "sto/ksq_bydd_trd"
        private const val KOSPI_ISSUES = "sto/stk_isu_base_info"
        private const val KOSDAQ_ISSUES = "sto/ksq_isu_base_info"

        // 2025-01-02(목)은 개장일, 2025-01-01(수)은 휴장일임
        private const val PROBE_DAY = "20250102"
        private const val HOLIDAY = "20250101"
        private const val LOOKBACK_DAYS = 7L
        private const val CALL_GAP_MILLIS = 1_000L
        private const val FIXTURE_ROWS = 5
        private val SEOUL = ZoneId.of("Asia/Seoul")
        private val BAS_DD = DateTimeFormatter.BASIC_ISO_DATE
        private val NUMBER_WITH_COMMA = Regex("""-?\d{1,3}(,\d{3})+(\.\d+)?""")
        private val MISSING_CANDIDATES = setOf("-", "", " ", "N/A", "null")
        private val LIMIT_HEADER_HINTS = listOf("limit", "retry", "quota", "remain")

        private val DAILY_FIELDS =
            setOf(
                "BAS_DD",
                "ISU_CD",
                "ISU_NM",
                "MKT_NM",
                "SECT_TP_NM",
                "TDD_CLSPRC",
                "CMPPREVDD_PRC",
                "FLUC_RT",
                "TDD_OPNPRC",
                "TDD_HGPRC",
                "TDD_LWPRC",
                "ACC_TRDVOL",
                "ACC_TRDVAL",
                "MKTCAP",
                "LIST_SHRS",
            )
        private val ISSUE_FIELDS =
            setOf(
                "ISU_CD",
                "ISU_SRT_CD",
                "ISU_NM",
                "ISU_ABBRV",
                "ISU_ENG_NM",
                "LIST_DD",
                "MKT_TP_NM",
                "SECUGRP_NM",
                "SECT_TP_NM",
                "KIND_STKCERT_TP_NM",
                "PARVAL",
                "LIST_SHRS",
            )
        private val ETF_FIELDS =
            setOf(
                "BAS_DD",
                "ISU_CD",
                "ISU_NM",
                "TDD_CLSPRC",
                "NAV",
                "ACC_TRDVOL",
                "ACC_TRDVAL",
                "MKTCAP",
                "INVSTASST_NETASST_TOTAMT",
                "LIST_SHRS",
                "IDX_IND_NM",
                "OBJ_STKPRC_IDX",
            )
        private val INDEX_FIELDS =
            setOf(
                "BAS_DD",
                "IDX_CLSS",
                "IDX_NM",
                "CLSPRC_IDX",
                "CMPPREVDD_IDX",
                "FLUC_RT",
                "OPNPRC_IDX",
                "HGPRC_IDX",
                "LWPRC_IDX",
                "ACC_TRDVOL",
                "ACC_TRDVAL",
                "MKTCAP",
            )

        private val EXPECTED_FIELDS =
            linkedMapOf(
                KOSPI_DAILY to DAILY_FIELDS,
                KOSDAQ_DAILY to DAILY_FIELDS,
                KOSPI_ISSUES to ISSUE_FIELDS,
                KOSDAQ_ISSUES to ISSUE_FIELDS,
                "etp/etf_bydd_trd" to ETF_FIELDS,
                "idx/kospi_dd_trd" to INDEX_FIELDS,
                "idx/kosdaq_dd_trd" to INDEX_FIELDS,
                "idx/krx_dd_trd" to INDEX_FIELDS,
            )
    }
}
