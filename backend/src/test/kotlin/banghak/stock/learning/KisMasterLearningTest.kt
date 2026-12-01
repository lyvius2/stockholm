package banghak.stock.learning

import banghak.stock.engine.adapter.out.kis.KisMasterBoard
import banghak.stock.engine.adapter.out.kis.KisMasterFile
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.ByteArrayInputStream
import java.nio.charset.Charset
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream
import okhttp3.MediaType.Companion.toMediaType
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
 * 한국투자증권 종목 마스터 파일 학습 테스트(인증 없는 공개 파일, 읽기 전용).
 * KRX Open API가 유가증권 관리종목을 주지 않아 대신 쓸 수 있는지 확인함.
 * 값의 뜻이 문서에 없으므로 코스닥은 KRX 소속부의 관리종목 목록과 맞춰 열 위치와 값을 실측함.
 * 확인한 사실은 build/learning/kis/findings.txt에 한 줄씩 남김.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class KisMasterLearningTest : LearningTestSupport() {
    private val client = httpClient()
    private val mapper = ObjectMapper()
    private lateinit var kospi: List<MasterLine>
    private lateinit var kosdaq: List<MasterLine>
    private val contents = mutableMapOf<String, ByteArray>()

    @BeforeAll
    fun download() {
        Files.createDirectories(findingsFile().parent)
        Files.deleteIfExists(findingsFile())
        kospi = fetchMaster("kospi_code")
        kosdaq = fetchMaster("kosdaq_code")
    }

    @Test
    @Order(1)
    @DisplayName("두 파일 모두 한 줄에 한 종목이고, 줄 길이와 종목코드 길이 분포를 기록함")
    fun fileShape() {
        listOf("유가증권" to kospi, "코스닥" to kosdaq).forEach { (label, lines) ->
            finding("$label 줄 수 ${lines.size}, 줄 길이(바이트) 분포 ${countBy(lines) { it.bytes.size }}")
            finding(
                "$label 종목코드 길이 분포 ${countBy(lines) { it.code.length }}, 예 ${lines.first().code} ${lines.first().name}"
            )
        }

        assertThat(kospi).isNotEmpty()
        assertThat(kosdaq).isNotEmpty()
    }

    @Test
    @Order(2)
    @DisplayName("샘플 코드의 열 배치대로 읽으면 상장일자 자리가 날짜로 읽힘")
    fun layoutHoldsUpToListingDate() {
        val kospiDates = dateShare(kospi, KOSPI)
        val kosdaqDates = dateShare(kosdaq, KOSDAQ)
        finding("유가증권 상장일자 자리가 날짜인 비율 $kospiDates")
        finding("코스닥 상장일자 자리가 날짜인 비율 $kosdaqDates")

        assertThat(kospiDates).isGreaterThan(MOSTLY)
        assertThat(kosdaqDates).isGreaterThan(MOSTLY)
    }

    @Test
    @Order(3)
    @DisplayName("코스닥 관리종목 열은 KRX 소속부의 관리종목 목록과 맞는 자리에 있고, 그 값을 기록함")
    fun kosdaqAdministrativeMatchesKrx() {
        val krx = krxKosdaqSections()
        val administrative = krx.filterValues { it == "관리종목(소속부없음)" }.keys
        val alerted = krx.filterValues { it == "투자주의환기종목(소속부없음)" }.keys
        val known = kosdaq.filter { it.code in krx.keys }

        val best = bestColumn(known, administrative)
        val alertBest = bestColumn(known, alerted)
        finding(
            "KRX 코스닥 관리종목 ${administrative.size}, 투자주의환기 ${alerted.size}, 마스터와 겹치는 종목 ${known.size}"
        )
        finding("관리종목과 가장 잘 맞는 자리: $best (샘플 코드 기준 자리 ${KOSDAQ.administrative})")
        finding("투자주의환기와 가장 잘 맞는 자리: $alertBest")

        assertThat(best.offset).isEqualTo(KOSDAQ.administrative)
        assertThat(best.similarity).isGreaterThan(MOSTLY)
    }

    @Test
    @Order(4)
    @DisplayName("유가증권·코스닥의 거래정지·정리매매·관리종목·시장경고·저유동성 값 분포와 유가증권 관리종목 이름을 기록함")
    fun flagValues() {
        listOf("유가증권" to (kospi to KOSPI), "코스닥" to (kosdaq to KOSDAQ)).forEach { (label, pair) ->
            val (lines, layout) = pair
            layout.flags().forEach { (name, range) ->
                finding("$label $name 값 분포 ${countBy(lines) { it.tail(layout, range) }}")
            }
        }
        val flagged = kospi.filter {
            it.tail(KOSPI, KOSPI.administrative..KOSPI.administrative) == "Y"
        }
        finding(
            "유가증권 관리종목(Y) ${flagged.size}종목: ${flagged.joinToString { "${it.code} ${it.name}" }}"
        )

        assertThat(
                countBy(kospi) { it.tail(KOSPI, KOSPI.administrative..KOSPI.administrative) }.keys
            )
            .hasSizeLessThanOrEqualTo(FLAG_ALPHABET)
    }

    @Test
    @Order(5)
    @DisplayName("제품의 해석기가 실제 파일을 줄 길이 검사까지 통과하며 읽고, 관리종목 수가 위에서 센 값과 같음")
    fun productionParserReadsRealFiles() {
        val kospiRows = KisMasterFile.parse(KisMasterBoard.KOSPI, contents.getValue("kospi_code"))
        val kosdaqRows =
            KisMasterFile.parse(KisMasterBoard.KOSDAQ, contents.getValue("kosdaq_code"))

        assertThat(kospiRows.count { it.isAdministrative })
            .isEqualTo(administrativeCount(kospi, KOSPI))
        assertThat(kosdaqRows.count { it.isAdministrative })
            .isEqualTo(administrativeCount(kosdaq, KOSDAQ))
        assertThat(kospiRows.map { it.code }).contains("005930")
    }

    private fun administrativeCount(lines: List<MasterLine>, layout: Layout): Int = lines.count {
        it.tail(layout, layout.administrative..layout.administrative) == "Y"
    }

    private fun fetchMaster(name: String): List<MasterLine> {
        val request = Request.Builder().url("$BASE/$name.mst.zip").get().build()
        client.newCall(request).execute().use { response ->
            val zipped = response.body.bytes()
            finding(
                "$name: HTTP ${response.code}, 압축 ${zipped.size}바이트, Last-Modified ${response.header("Last-Modified")}"
            )
            assertThat(response.code).isEqualTo(200)
            val content = unzip(zipped)
            contents[name] = content
            return parse(content)
        }
    }

    // 받은 파일은 믿을 수 없는 입력이므로 디스크에 풀지 않고 메모리에서 크기를 제한해 읽음.
    private fun unzip(zipped: ByteArray): ByteArray =
        ZipInputStream(ByteArrayInputStream(zipped)).use { zip ->
            checkNotNull(zip.nextEntry) { "zip 안에 파일이 없음" }
            val content = zip.readNBytes(MAX_MASTER_BYTES)
            check(zip.read() == -1) { "마스터 파일이 ${MAX_MASTER_BYTES}바이트를 넘음" }
            content
        }

    private fun parse(content: ByteArray): List<MasterLine> =
        splitLines(content)
            .filter { it.size > HEAD_FIXED }
            .map { bytes ->
                MasterLine(
                    code = String(bytes, 0, CODE_WIDTH, CP949).trim(),
                    name = String(bytes, HEAD_FIXED, nameLength(bytes), CP949).trim(),
                    bytes = bytes,
                )
            }

    // 이름 길이는 시장마다 꼬리 길이가 달라 정확히 알 수 없으므로 표시용으로 앞 40바이트만 읽음.
    private fun nameLength(bytes: ByteArray): Int = minOf(NAME_PREVIEW, bytes.size - HEAD_FIXED)

    private fun splitLines(content: ByteArray): List<ByteArray> {
        val lines = mutableListOf<ByteArray>()
        var start = 0
        content.forEachIndexed { index, byte ->
            if (byte == NEWLINE) {
                val end =
                    if (index > start && content[index - 1] == CARRIAGE_RETURN) index - 1 else index
                lines += content.copyOfRange(start, end)
                start = index + 1
            }
        }
        if (start < content.size) lines += content.copyOfRange(start, content.size)
        return lines
    }

    private fun dateShare(lines: List<MasterLine>, layout: Layout): Double =
        lines.count { line ->
            runCatching { LocalDate.parse(line.tail(layout, layout.listingDate), BASIC_DATE) }
                .isSuccess
        } / lines.size.toDouble()

    private fun bestColumn(lines: List<MasterLine>, expected: Set<String>): ColumnMatch =
        (0 until KOSDAQ.tailLength)
            .map { offset ->
                val marked =
                    lines.filter { it.tail(KOSDAQ, offset..offset) == "Y" }.map { it.code }.toSet()
                val union = (marked + expected).size
                ColumnMatch(
                    offset = offset,
                    similarity =
                        if (union == 0) 0.0 else marked.intersect(expected).size / union.toDouble(),
                    markedOnly = (marked - expected).size,
                    expectedOnly = (expected - marked).size,
                )
            }
            .maxBy { it.similarity }

    private fun krxKosdaqSections(): Map<String, String> {
        val authKey = requireSecret("KRX_API_KEY")
        val today = LocalDate.now(SEOUL)
        val rows =
            (1..LOOKBACK_DAYS).firstNotNullOf { daysAgo ->
                krxIssues(authKey, today.minusDays(daysAgo).format(BASIC_DATE)).takeIf {
                    it.size() > 0
                }
            }
        return rows.associate { it.path("ISU_SRT_CD").asText() to it.path("SECT_TP_NM").asText() }
    }

    private fun krxIssues(authKey: String, basDd: String): JsonNode {
        Thread.sleep(CALL_GAP_MILLIS)
        val request =
            Request.Builder()
                .url(KRX_KOSDAQ_ISSUES)
                .header("AUTH_KEY", authKey)
                .post("""{"basDd":"$basDd"}""".toRequestBody("application/json".toMediaType()))
                .build()
        client.newCall(request).execute().use { response ->
            return mapper.readTree(response.body.string()).path("OutBlock_1")
        }
    }

    private fun <T> countBy(lines: List<MasterLine>, key: (MasterLine) -> T): Map<T, Int> =
        lines.groupingBy(key).eachCount()

    private fun finding(line: String) {
        Files.writeString(
            findingsFile(),
            line + "\n",
            StandardOpenOption.CREATE,
            StandardOpenOption.APPEND,
        )
    }

    private fun findingsFile(): Path = Path.of("build/learning/kis/findings.txt")

    private class MasterLine(val code: String, val name: String, val bytes: ByteArray) {
        fun tail(layout: Layout, range: IntRange): String {
            val start = bytes.size - layout.tailLength + range.first
            if (start < 0) return ""
            return String(bytes, start, range.last - range.first + 1, Charsets.US_ASCII)
        }
    }

    /**
     * 줄 끝 속성 영역의 길이와, 그 안에서 확인할 열의 자리(0부터).
     * 한국투자증권 공식 샘플 코드의 열 폭을 더해 구함.
     */
    private data class Layout(
        val tailLength: Int,
        val illiquid: Int,
        val overheated: Int,
        val halted: Int,
        val listingDate: IntRange,
    ) {
        val liquidation: Int = halted + 1
        val administrative: Int = halted + 2
        val marketWarning: IntRange = (halted + 3)..(halted + 4)
        val warningNotice: Int = halted + 5
        val unfaithfulDisclosure: Int = halted + 6

        fun flags(): List<Pair<String, IntRange>> =
            listOf(
                "저유동성" to illiquid..illiquid,
                "단기과열" to overheated..overheated,
                "거래정지" to halted..halted,
                "정리매매" to liquidation..liquidation,
                "관리종목" to administrative..administrative,
                "시장경고" to marketWarning,
                "경고예고" to warningNotice..warningNotice,
                "불성실공시" to unfaithfulDisclosure..unfaithfulDisclosure,
            )
    }

    private data class ColumnMatch(
        val offset: Int,
        val similarity: Double,
        val markedOnly: Int,
        val expectedOnly: Int,
    )

    companion object {
        private const val BASE = "https://new.real.download.dws.co.kr/common/master"
        private const val KRX_KOSDAQ_ISSUES =
            "https://data-dbg.krx.co.kr/svc/apis/sto/ksq_isu_base_info"
        private const val MAX_MASTER_BYTES = 20 * 1024 * 1024
        private const val CODE_WIDTH = 9
        private const val HEAD_FIXED = 21
        private const val NAME_PREVIEW = 40
        private const val NEWLINE = '\n'.code.toByte()
        private const val CARRIAGE_RETURN = '\r'.code.toByte()
        private const val MOSTLY = 0.9
        private const val FLAG_ALPHABET = 3
        private const val LOOKBACK_DAYS = 7L
        private const val CALL_GAP_MILLIS = 1_000L
        private val CP949: Charset = Charset.forName("MS949")
        private val SEOUL = ZoneId.of("Asia/Seoul")
        private val BASIC_DATE = DateTimeFormatter.BASIC_ISO_DATE

        // 샘플 코드는 줄바꿈까지 228자(유가증권)·222자(코스닥)를 속성 영역으로 자르므로 줄바꿈을 뺀 길이임
        private val KOSPI =
            Layout(
                tailLength = 227,
                illiquid = 16,
                overheated = 32,
                halted = 60,
                listingDate = 105..112,
            )
        private val KOSDAQ =
            Layout(
                tailLength = 221,
                illiquid = 16,
                overheated = 27,
                halted = 55,
                listingDate = 100..107,
            )
    }
}
