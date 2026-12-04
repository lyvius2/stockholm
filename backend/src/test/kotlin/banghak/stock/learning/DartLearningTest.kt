package banghak.stock.learning

import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.guardrail.DisclosureClassifier
import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import banghak.stock.core.port.DividendReceiptQuery
import banghak.stock.engine.adapter.out.dart.DartCorpCodeAdapter
import banghak.stock.engine.adapter.out.dart.DartCorpCodeClient
import banghak.stock.engine.adapter.out.dart.DartDisclosureAdapter
import banghak.stock.engine.adapter.out.dart.DartDisclosureClient
import banghak.stock.engine.adapter.out.dart.DartDividendAdapter
import banghak.stock.engine.adapter.out.dart.DartDividendClient
import banghak.stock.engine.adapter.out.dart.DartDocumentAdapter
import banghak.stock.engine.adapter.out.dart.DartDocumentClient
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.shared.config.HttpProperties
import banghak.stock.shared.config.OkHttpConfig
import banghak.stock.shared.config.RetrofitFactory
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream
import okhttp3.HttpUrl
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
 * DART Open API 학습 테스트(읽기 전용).
 * 설계 때 개발가이드와 대조하지 못한 엔드포인트 이름·파라미터·응답 필드를 실제 응답으로 확인함.
 * 키가 쿼리에 실리므로 요청 주소는 어디에도 기록하지 않음.
 * 확인한 사실은 build/learning/dart/findings.txt에 한 줄씩 남기고, 응답은 몇 행만 잘라 WireMock 픽스처로 저장함.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class DartLearningTest : LearningTestSupport() {
    private val mapper = ObjectMapper()
    private lateinit var client: OkHttpClient
    private lateinit var apiKey: String

    @BeforeAll
    fun prepare() {
        apiKey = requireSecret("DART_API_KEY")
        client = httpClient()
        Files.createDirectories(findingsFile().parent)
        Files.deleteIfExists(findingsFile())
    }

    @Test
    @Order(1)
    @DisplayName("기업개황: 업종 코드·결산월·시장 구분 필드를 기록함")
    fun company() {
        val reply = json("company", "corp_code" to SAMSUNG)
        finding("company: ${reply.summary()}, 필드 ${reply.body.fieldNames().asSequence().toList()}")
        finding(
            "company 값: corp_cls=${reply.text("corp_cls")}, induty_code=${reply.text("induty_code")}, " +
                "acc_mt=${reply.text("acc_mt")}, stock_code=${reply.text("stock_code")}, est_dt=${reply.text("est_dt")}"
        )
        saveFixture("company", reply.body)

        assertThat(reply.status).isEqualTo(OK)
    }

    @Test
    @Order(2)
    @DisplayName("공시검색: 회사 없이 하루치를 받는 모양과 쪽 나눔, 기간 제한을 기록함")
    fun disclosureList() {
        val day = recentDisclosureDay()
        val firstPage = json("list", "bgn_de" to day, "end_de" to day, "page_count" to "100")
        finding(
            "list($day, 회사 없음): ${firstPage.summary()}, total_count=${firstPage.text("total_count")}, " +
                "total_page=${firstPage.text("total_page")}, 필드 ${firstPage.rowFields()}"
        )
        finding("list 첫 행: ${firstPage.rows().firstOrNull()}")
        finding(
            "list corp_cls 분포: ${firstPage.rows().groupBy { it.path("corp_cls").asText() }.mapValues { it.value.size }}"
        )
        saveFixture("list", firstPage.trimmed())

        val fourMonths =
            json("list", "bgn_de" to "20250101", "end_de" to "20250501", "page_count" to "10")
        finding("list 회사 없이 넉 달 범위: ${fourMonths.summary()}")
        val bigPage = json("list", "bgn_de" to day, "end_de" to day, "page_count" to "1000")
        finding("list page_count=1000: ${bigPage.summary()}, 받은 행 ${bigPage.rows().size}")

        assertThat(firstPage.status).isEqualTo(OK)
    }

    @Test
    @Order(3)
    @DisplayName("거래소 공시에서 관리종목 지정·해제 보고서명이 잡히는지 기록함")
    fun administrativeDesignations() {
        val names = mutableListOf<String>()
        var totalCount = 0
        var page = 1
        do {
            val reply =
                json(
                    "list",
                    "bgn_de" to "20250315",
                    "end_de" to "20250415",
                    "pblntf_ty" to "I",
                    "page_no" to page.toString(),
                    "page_count" to "100",
                )
            names += reply.rows().map { it.path("report_nm").asText() }
            val totalPage = reply.body.path("total_page").asInt(1)
            totalCount = reply.body.path("total_count").asInt()
            page++
        } while (page <= minOf(totalPage, MAX_PAGES))
        val administrative = names.filter { "관리종목" in it }
        finding(
            "거래소 공시(2025-03-15~04-15, 전체 ${totalCount}건 중 읽은 것) ${names.size}건 중 '관리종목' 포함 ${administrative.size}건"
        )
        finding("관리종목 보고서명 종류: ${administrative.groupBy { it.trim() }.mapValues { it.value.size }}")
        finding(
            "거래소 공시 보고서명 상위: " +
                names
                    .groupBy { it.trim() }
                    .mapValues { it.value.size }
                    .entries
                    .sortedByDescending { it.value }
                    .take(25)
        )

        assertThat(names).isNotEmpty()
    }

    @Test
    @Order(4)
    @DisplayName("재무·배당·지분 API의 이름이 맞는지와 응답 필드를 기록함")
    fun periodicReportApis() {
        val annual = arrayOf("corp_code" to SAMSUNG, "bsns_year" to "2024", "reprt_code" to "11011")
        val probes =
            listOf(
                Probe("fnlttSinglAcntAll", *annual, "fs_div" to "CFS"),
                Probe("fnlttSinglAcnt", *annual),
                Probe(
                    "fnlttMultiAcnt",
                    "corp_code" to "$SAMSUNG,$HYNIX",
                    "bsns_year" to "2024",
                    "reprt_code" to "11011",
                ),
                Probe("fnlttSinglIndx", *annual, "idx_cl_code" to "M210000"),
                Probe("alotMatter", *annual),
                Probe("majorstock", "corp_code" to SAMSUNG),
                Probe("elestock", "corp_code" to SAMSUNG),
            )
        probes.forEach { probe ->
            val reply = json(probe.api, *probe.params)
            finding(
                "${probe.api}: ${reply.summary()}, 행 ${reply.rows().size}, 필드 ${reply.rowFields()}"
            )
            if (probe.api !in PERSONAL_NAME_APIS) saveFixture(probe.api, reply.trimmed())
        }
        val accounts = json("fnlttSinglAcntAll", *annual, "fs_div" to "CFS").rows()
        finding(
            "fnlttSinglAcntAll sj_div 분포: ${accounts.groupBy { it.path("sj_div").asText() }.mapValues { it.value.size }}"
        )
        finding(
            "fnlttSinglAcntAll 주요 계정: " +
                accounts
                    .filter { it.path("account_id").asText() in KEY_ACCOUNTS }
                    .map {
                        "${it.path("sj_div").asText()}/${it.path("account_id").asText()}/${it.path("account_nm").asText()}=${it.path("thstrm_amount").asText()}"
                    }
        )
        finding(
            "alotMatter 행: ${json("alotMatter", *annual).rows().map { "${it.path("se").asText()}|${it.path("stock_knd").asText()}|${it.path("thstrm").asText()}" }}"
        )

        assertThat(accounts).isNotEmpty()
    }

    @Test
    @Order(21)
    @DisplayName("현금·현물배당 결정 공시의 원문에서 주당 배당금·기준일·지급일이 어떤 모양으로 오는지 기록하고 픽스처로 남김")
    fun dividendDecisionDocument() {
        DIVIDEND_DECISIONS.forEach { receiptNo ->
            // 거래소 수시공시는 원문 파일이 없다는 오류 XML이 올 수 있어 그 내용을 그대로 기록함
            val entries = runCatching {
                zip("document.xml", "rcept_no" to receiptNo)
            }
                .getOrElse {
                    finding("배당 결정 원문[$receiptNo]: 받지 못함 — ${it.message}")
                    return@forEach
                }
            finding("배당 결정 원문[$receiptNo]: 파일 ${entries.mapValues { it.value.size }}")
            val (name, bytes) = entries.entries.first()
            finding("  줄: ${tableRows(bytes)}")
            val target =
                Path.of("src/test/resources/wiremock/dart/document-dividend-$receiptNo.xml")
            if (!Files.exists(target)) Files.write(target, bytes)
            finding("  픽스처 ${target.fileName}($name)")
        }
    }

    @Test
    @Order(22)
    @DisplayName("한 회사의 배당 결정 공시를 여러 해 거슬러 찾을 수 있는지, 분기배당·정정·옛 서식의 원문이 어떤 모양인지 기록함")
    fun dividendDecisionHistory() {
        val pages =
            (1..3).map {
                json(
                    "list",
                    "corp_code" to SAMSUNG,
                    "bgn_de" to "20150101",
                    "end_de" to "20261231",
                    "pblntf_ty" to "I",
                    "page_no" to it.toString(),
                    "page_count" to "100",
                )
            }
        finding(
            "list(삼성전자, 2015~2026, 거래소공시): ${pages.first().summary()}, " +
                "total_count=${pages.first().text("total_count")}, total_page=${pages.first().text("total_page")}"
        )
        val decisions =
            pages
                .flatMap { it.rows() }
                .filter { it.path("report_nm").asText().contains("배당결정") }
                .map {
                    it.path("rcept_dt").asText() to
                        it.path("report_nm").asText().trim() to
                        it.path("rcept_no").asText()
                }
        finding(
            "  배당 결정 ${decisions.size}건: ${decisions.map { "${it.first.first} ${it.first.second}" }}"
        )
        val corrections = decisions.filter { it.first.second.startsWith("[") }.take(2)
        val samples = (decisions.take(2) + decisions.takeLast(2) + corrections).distinct()
        samples.forEach { (head, receiptNo) ->
            val entries = runCatching { zip("document.xml", "rcept_no" to receiptNo) }.getOrNull()
            if (entries == null) {
                finding("  원문[${head.first} ${head.second}]: 받지 못함")
                return@forEach
            }
            finding("  원문[${head.first} ${head.second}]: ${tableRows(entries.values.first())}")
        }
        assertThat(pages.first().status).isEqualTo(OK)

        // 지주회사는 자회사의 배당 결정도 같은 이름으로 공시하므로 보고서 이름이 어떻게 다른지 기록함
        val holdingNames =
            (1..5)
                .flatMap {
                    json(
                            "list",
                            "corp_code" to BANK_HOLDING,
                            "bgn_de" to "20200101",
                            "end_de" to "20261231",
                            "pblntf_ty" to "I",
                            "page_no" to it.toString(),
                            "page_count" to "100",
                        )
                        .rows()
                }
                .filter { it.path("report_nm").asText().contains("배당") }
                .groupingBy { it.path("report_nm").asText().trim() }
                .eachCount()
        finding("list(금융지주, 2020~2026, 거래소공시)의 배당 관련 보고서 이름: $holdingNames")
    }

    @Test
    @Order(20)
    @DisplayName("제조·금융지주·보험 표본의 재무제표에서 표준 항목으로 쓸 계정 식별자를 기록하고 픽스처로 남김")
    fun financialStatementAccounts() {
        val statementKinds = setOf("BS", "IS", "CIS")
        FINANCIAL_SAMPLES.forEach { (label, corpCode) ->
            val reply =
                json(
                    "fnlttSinglAcntAll",
                    "corp_code" to corpCode,
                    "bsns_year" to "2025",
                    "reprt_code" to "11011",
                    "fs_div" to "CFS",
                )
            val statements = reply.rows().filter { it.path("sj_div").asText() in statementKinds }
            finding(
                "fnlttSinglAcntAll[$label 2025 CFS]: ${reply.summary()}, 행 ${reply.rows().size}"
            )
            finding(
                "  재무상태표·손익계산서 항목: " +
                    statements.map {
                        "${it.path("sj_div").asText()}/${it.path("account_id").asText()}/${it.path("account_nm").asText()}"
                    }
            )
            val fixture = reply.body.deepCopy<com.fasterxml.jackson.databind.node.ObjectNode>()
            fixture.putArray("list").addAll(statements)
            saveFixture("fnlttSinglAcntAll-$label", fixture)
        }
    }

    @Test
    @Order(5)
    @DisplayName("주요사항보고서 API 이름 후보가 실제로 있는지 상태 코드로 가려 기록함")
    fun materialEventApiNames() {
        val unknown = json("noSuchApiForLearning", "corp_code" to SAMSUNG)
        finding("없는 API 이름의 응답: ${unknown.summary()}")
        MATERIAL_EVENT_APIS.forEach { (api, label) ->
            val reply =
                json(api, "corp_code" to SAMSUNG, "bgn_de" to "20150101", "end_de" to "20251231")
            finding(
                "$api($label): ${reply.summary()}, 행 ${reply.rows().size}, 필드 ${reply.rowFields()}"
            )
        }

        assertThat(unknown.status).isNotEqualTo(OK)
    }

    @Test
    @Order(6)
    @DisplayName("고유번호 파일: zip 안 파일 이름·크기와 상장사 수를 기록함")
    fun corpCodeFile() {
        val entries = zip("corpCode.xml")
        val xml = String(entries.values.first(), Charsets.UTF_8)
        val total = Regex("<list>").findAll(xml).count()
        val listed = Regex("<stock_code>\\s*[0-9A-Z]{6}\\s*</stock_code>").findAll(xml).count()
        finding(
            "corpCode.xml: 파일 ${entries.mapValues { it.value.size }}, 선언 ${xml.take(60).replace("\n", " ")}"
        )
        finding(
            "corpCode.xml: 회사 $total, 종목코드 있는 회사 $listed, 태그 ${Regex("<list>(.*?)</list>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)?.let { Regex("<(\\w+)>").findAll(it).map { m -> m.groupValues[1] }.toList() }}"
        )

        assertThat(listed).isGreaterThan(1000)
    }

    @Test
    @Order(7)
    @DisplayName("공시 원문: zip 안 파일 이름·크기·문서 머리를 기록함")
    fun documentFile() {
        val reports =
            json(
                "list",
                "corp_code" to SAMSUNG,
                "bgn_de" to "20250101",
                "end_de" to "20250331",
                "pblntf_ty" to "A",
            )
        val annual = reports.rows().first()
        finding(
            "원문 대상: ${annual.path("report_nm").asText().trim()} (${annual.path("rcept_dt").asText()})"
        )
        val entries = zip("document.xml", "rcept_no" to annual.path("rcept_no").asText())
        finding("document.xml: 파일 ${entries.mapValues { it.value.size }}")
        val head =
            String(
                entries.values.first(),
                0,
                minOf(400, entries.values.first().size),
                Charsets.UTF_8,
            )
        finding("document.xml 머리: ${head.replace(Regex("\\s+"), " ")}")

        assertThat(entries).isNotEmpty()
    }

    @Test
    @Order(8)
    @DisplayName("제품의 공시 어댑터와 분류 규칙을 실제 하루치 공시에 돌려 분류별 건수와 보고서명을 기록함")
    fun productionAdapterClassifiesRealDisclosures() {
        val retrofit =
            RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties()))
                .create("https://opendart.fss.or.kr/".toHttpUrl())
        val adapter =
            DartDisclosureAdapter(
                retrofit.create(DartDisclosureClient::class.java),
                object : SecretReader {
                    override fun read(key: SecretKey) = SecretValue.of(apiKey)
                },
            )
        val day = LocalDate.parse(recentDisclosureDay(), BASIC_DATE)
        val first = adapter.list(day, day, 1)
        val entries =
            first.entries +
                (2..first.totalPages).flatMap {
                    pause()
                    adapter.list(day, day, it).entries
                }
        val byCategory = entries.groupBy { DisclosureClassifier.classify(it) }
        finding(
            "제품 어댑터($day): 전체 ${first.totalCount}건 중 읽은 것 ${entries.size}, 상장 종목 ${entries.count { it.symbol != null }}, 정정 ${entries.count { it.isCorrection }}"
        )
        finding("분류별 건수: ${byCategory.mapValues { it.value.size }}")
        finding(
            "악재로 분류된 보고서명: ${byCategory[DisclosureCategory.BAD].orEmpty().map { it.normalizedName }.groupBy { it }.mapValues { it.value.size }}"
        )
        finding(
            "호재로 분류된 보고서명: ${byCategory[DisclosureCategory.GOOD].orEmpty().map { it.normalizedName }.groupBy { it }.mapValues { it.value.size }}"
        )
        finding(
            "미분류 상위: " +
                byCategory[DisclosureCategory.UNCLASSIFIED]
                    .orEmpty()
                    .map { it.baseName }
                    .groupBy { it }
                    .mapValues { it.value.size }
                    .entries
                    .sortedByDescending { it.value }
                    .take(30)
        )

        assertThat(entries).hasSize(first.totalCount)
    }

    @Test
    @Order(9)
    @DisplayName("제품의 고유번호 어댑터가 실제 파일을 흘려 읽어 종목마다 법인 하나를 돌려줌")
    fun productionAdapterReadsCorpCodes() {
        val retrofit =
            RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties()))
                .create("https://opendart.fss.or.kr/".toHttpUrl())
        val adapter =
            DartCorpCodeAdapter(
                retrofit.create(DartCorpCodeClient::class.java),
                object : SecretReader {
                    override fun read(key: SecretKey) = SecretValue.of(apiKey)
                },
            )
        pause()

        val corps = adapter.listedCorps()

        finding(
            "제품 고유번호 어댑터: 종목 ${corps.size}개, 삼성전자 ${corps.firstOrNull { it.symbol.code == "005930" }}"
        )
        assertThat(corps.map { it.symbol }).doesNotHaveDuplicates()
        assertThat(corps.first { it.symbol.code == "005930" }.corpCode).isEqualTo(SAMSUNG)
    }

    @Test
    @Order(23)
    @DisplayName("제품의 배당 어댑터가 실제 공시 목록과 원문에서 여섯 해의 배당 결정을 읽음")
    fun productionAdapterReadsDividendDecisions() {
        val retrofit =
            RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties()))
                .create("https://opendart.fss.or.kr/".toHttpUrl())
        val adapter =
            DartDividendAdapter(
                retrofit.create(DartDividendClient::class.java),
                object : SecretReader {
                    override fun read(key: SecretKey) = SecretValue.of(apiKey)
                },
            )
        val today = LocalDate.now(SEOUL)
        listOf("삼성전자" to SAMSUNG, "금융지주" to BANK_HOLDING).forEach { (label, corpCode) ->
            val query = DividendReceiptQuery(corpCode, LocalDate.of(today.year - 6, 1, 1), today)
            pause()
            val first = adapter.receiptPage(query, 1)
            val receipts =
                first.receipts +
                    (2..first.totalPages).flatMap {
                        pause()
                        adapter.receiptPage(query, it).receipts
                    }
            val decisions = receipts.map {
                pause()
                adapter.decision(it)
            }
            finding("제품 배당 어댑터[$label]: 목록 ${first.totalPages}쪽, 배당 결정 ${receipts.size}건")
            decisions.forEach {
                finding(
                    "  ${it.receiptNo} ${it.kind} 기준일 ${it.recordDate} 지급 ${it.payableOn} " +
                        "보통 ${it.commonPerShare?.amount} 종류 ${it.preferredPerShare?.amount}"
                )
            }
            assertThat(decisions).isNotEmpty()
            assertThat(decisions).allMatch { it.recordDate != null && it.commonPerShare != null }
        }
    }

    @Test
    @Order(24)
    @DisplayName("제품의 원문 어댑터가 유형별 실제 공시를 글로 풀어, 절 제목·글자 수와 앞부분을 기록하고 build 폴더에 남김")
    fun productionAdapterReadsDocumentBodies() {
        val retrofit =
            RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties()))
                .create("https://opendart.fss.or.kr/".toHttpUrl())
        val adapter =
            DartDocumentAdapter(
                retrofit.create(DartDocumentClient::class.java),
                object : SecretReader {
                    override fun read(key: SecretKey) = SecretValue.of(apiKey)
                },
            )
        val folder = Path.of("build/learning/dart/bodies")
        Files.createDirectories(folder)
        val samples =
            listOf(
                "20261204000597" to "주요사항보고서(유상증자결정)",
                "20261201000346" to "주요사항보고서(회사합병결정)",
                "20261204900605" to "소송등의제기ㆍ신청(일정금액이상의청구)",
                "20261204800873" to "풍문또는보도에대한해명(미확정)",
                "20261202800363" to "연결재무제표기준영업(잠정)실적(공정공시)",
                "20261204000462" to "분기보고서 (2026.09)",
            )
        samples.forEach { (receiptNo, reportName) ->
            val entry =
                KrDisclosureEntry(
                    receiptNo,
                    "00000000",
                    "표본",
                    null,
                    reportName,
                    "표본",
                    LocalDate.now(SEOUL),
                    "",
                )
            val whole = adapter.body(entry)
            val focused = whole?.focusedOn(entry)
            val text = focused?.plainText().orEmpty()
            Files.writeString(folder.resolve("$receiptNo.txt"), text)
            finding(
                "제품 원문 어댑터[$reportName]: 절 ${whole?.sections?.size} → ${focused?.sections?.size}, 글자 ${text.length}"
            )
            finding("  절 제목: ${focused?.sections?.map { it.title }?.take(8)}")
            finding("  앞부분: ${text.take(240).replace("\n", " ⏎ ")}")
            assertThat(text).isNotBlank()
        }
    }

    @Test
    @Order(12)
    @DisplayName("유형별 공시 원문: zip 안 파일 수·크기·인코딩·꼬리표 종류·글자 수를 기록하고 표본을 build 폴더에 남김")
    fun documentShapesByKind() {
        val samples =
            listOf(
                "20261204000597" to "주요사항보고서(유상증자결정)",
                "20261201000346" to "주요사항보고서(회사합병결정)",
                "20261204800564" to "기재정정 주요사항보고서(자회사)",
                "20261204900605" to "소송등의제기",
                "20261204900753" to "타인에대한채무보증결정",
                "20261204900421" to "주식소각결정",
                "20261204800873" to "풍문또는보도에대한해명",
                "20261202800363" to "영업(잠정)실적(공정공시)",
                "20261204900872" to "기재정정 감사보고서제출",
                "20261204000462" to "분기보고서",
            )
        val folder = Path.of("build/learning/dart/documents")
        Files.createDirectories(folder)
        samples.forEach { (receiptNo, kind) ->
            val entries = runCatching {
                zip("document.xml", "rcept_no" to receiptNo)
            }
                .getOrElse {
                    finding("원문 $kind($receiptNo): 받지 못함 ${it.message?.take(120)}")
                    return@forEach
                }
            entries.forEach { (name, bytes) ->
                Files.write(folder.resolve(name.replace('/', '_')), bytes)
                val decoder =
                    Charsets.UTF_8.newDecoder()
                        .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                val (charset, text) =
                    runCatching {
                        "UTF-8" to decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
                    }
                        .getOrElse { "EUC-KR" to String(bytes, charset("EUC-KR")) }
                val tags =
                    Regex("<([A-Za-z][A-Za-z0-9-]*)")
                        .findAll(text)
                        .groupingBy { it.groupValues[1].uppercase() }
                        .eachCount()
                        .entries
                        .sortedByDescending { it.value }
                        .take(14)
                        .joinToString(" ") { "${it.key}:${it.value}" }
                val plain = text.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ")
                finding(
                    "원문 $kind($receiptNo) $name: ${bytes.size}바이트, $charset, 글자 ${plain.length}, 꼬리표 $tags"
                )
                finding("  머리: ${text.take(300).replace(Regex("\\s+"), " ")}")
            }
        }
    }

    private fun recentDisclosureDay(): String {
        val today = LocalDate.now(SEOUL)
        return (1..LOOKBACK_DAYS)
            .map { today.minusDays(it).format(BASIC_DATE) }
            .first {
                json("list", "bgn_de" to it, "end_de" to it, "page_count" to "1").status == OK
            }
    }

    private fun json(api: String, vararg params: Pair<String, String>): Reply {
        pause()
        client.newCall(Request.Builder().url(urlOf("$api.json", params)).build()).execute().use {
            response ->
            val text = response.body.string()
            val body =
                runCatching { mapper.readTree(text) }.getOrNull() ?: mapper.createObjectNode()
            return Reply(response.code, body)
        }
    }

    // 정상이면 zip, 오류면 XML 상태 문서가 오므로 zip이 아니면 머리만 기록하고 실패함
    private fun zip(file: String, vararg params: Pair<String, String>): Map<String, ByteArray> {
        pause()
        client.newCall(Request.Builder().url(urlOf(file, params)).build()).execute().use { response
            ->
            val bytes = response.body.byteStream().readNBytes(MAX_DOWNLOAD_BYTES)
            finding(
                "$file: HTTP ${response.code}, 받은 크기 ${bytes.size}, Content-Type ${response.header("Content-Type")}"
            )
            val entries = mutableMapOf<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                generateSequence { zip.nextEntry }
                    .forEach { entries[it.name] = zip.readNBytes(MAX_DOWNLOAD_BYTES) }
            }
            check(entries.isNotEmpty()) {
                "$file 이 zip이 아님: ${String(bytes, 0, minOf(200, bytes.size))}"
            }
            return entries
        }
    }

    // 원문은 머리에 euc-kr이라 적혀 있어도 UTF-8로 오는 경우가 있어, UTF-8로 풀리지 않을 때만 EUC-KR로 읽음
    private fun tableRows(bytes: ByteArray): List<String> {
        val decoder =
            Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
        val (charset, html) =
            runCatching { "UTF-8" to decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString() }
                .getOrElse { "EUC-KR" to String(bytes, charset("EUC-KR")) }
        val rows =
            Regex(
                    "<tr[^>]*>(.*?)</tr>",
                    setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
                )
                .findAll(html)
                .map { row ->
                    Regex(
                            "<t[dh][^>]*>(.*?)</t[dh]>",
                            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
                        )
                        .findAll(row.groupValues[1])
                        .joinToString(" | ") {
                            it.groupValues[1]
                                .replace(Regex("<[^>]+>"), "")
                                .replace("&nbsp;", " ")
                                .replace(Regex("\\s+"), " ")
                                .trim()
                                .take(60)
                        }
                }
                .toList()
        return listOf("인코딩 $charset") + rows
    }

    private fun urlOf(path: String, params: Array<out Pair<String, String>>): HttpUrl {
        val builder = "$BASE/$path".toHttpUrl().newBuilder().addQueryParameter("crtfc_key", apiKey)
        params.forEach { (name, value) -> builder.addQueryParameter(name, value) }
        return builder.build()
    }

    private fun pause() = Thread.sleep(CALL_GAP_MILLIS)

    private fun finding(line: String) {
        Files.writeString(
            findingsFile(),
            line + "\n",
            StandardOpenOption.CREATE,
            StandardOpenOption.APPEND,
        )
    }

    // 커밋된 픽스처가 실행마다 바뀌지 않게 파일이 없을 때만 저장함.
    private fun saveFixture(api: String, body: JsonNode) {
        val dir = Path.of("src/test/resources/wiremock/dart")
        Files.createDirectories(dir)
        val target = dir.resolve("$api.json")
        if (Files.exists(target)) return
        Files.writeString(target, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(body))
    }

    private fun findingsFile(): Path = Path.of("build/learning/dart/findings.txt")

    private inner class Reply(val http: Int, val body: JsonNode) {
        val status: String = body.path("status").asText()

        fun summary(): String = "HTTP $http, status $status(${body.path("message").asText()})"

        fun text(field: String): String = body.path(field).asText()

        fun rows(): List<JsonNode> = body.path("list").toList()

        fun rowFields(): List<String> =
            rows().firstOrNull()?.fieldNames()?.asSequence()?.toList().orEmpty()

        fun trimmed(): JsonNode {
            val copy = body.deepCopy<com.fasterxml.jackson.databind.node.ObjectNode>()
            if (copy.has("list")) copy.putArray("list").addAll(rows().take(FIXTURE_ROWS))
            return copy
        }
    }

    private class Probe(val api: String, vararg val params: Pair<String, String>)

    companion object {
        private const val BASE = "https://opendart.fss.or.kr/api"
        private const val OK = "000"
        private const val SAMSUNG = "00126380"
        private const val BANK_HOLDING = "00688996"
        // 2026-12 초에 접수된 현금·현물배당 결정 공시 두 건(한컴·KZ정밀)
        private val DIVIDEND_DECISIONS = listOf("20261201900304", "20261202900073")

        // 항목 구성이 서로 다른 업종 표본: 제조(삼성전자)·금융지주(KB금융)·보험(삼성생명)
        private val FINANCIAL_SAMPLES =
            listOf(
                "manufacturing" to SAMSUNG,
                "bank-holding" to BANK_HOLDING,
                "insurance" to "00126256",
            )
        private const val HYNIX = "00164779"
        private const val LOOKBACK_DAYS = 7L
        private const val MAX_PAGES = 200
        private const val FIXTURE_ROWS = 5
        private const val MAX_DOWNLOAD_BYTES = 64 * 1024 * 1024

        // 하루 20,000건 한도에 비해 적은 수지만 서버에 부담을 주지 않게 간격을 둠
        private const val CALL_GAP_MILLIS = 400L
        private val SEOUL = ZoneId.of("Asia/Seoul")
        private val BASIC_DATE = DateTimeFormatter.BASIC_ISO_DATE
        // 보고자 개인 이름이 실리므로 픽스처로 저장하지 않음
        private val PERSONAL_NAME_APIS = setOf("majorstock", "elestock")
        private val KEY_ACCOUNTS =
            setOf(
                "ifrs-full_Revenue",
                "dart_OperatingIncomeLoss",
                "ifrs-full_ProfitLoss",
                "ifrs-full_Equity",
                "ifrs-full_Liabilities",
                "ifrs-full_BasicEarningsLossPerShare",
            )
        private val MATERIAL_EVENT_APIS =
            listOf(
                "piicDecsn" to "유상증자 결정",
                "fricDecsn" to "무상증자 결정",
                "pifricDecsn" to "유무상증자 결정",
                "crDecsn" to "감자 결정",
                "cvbdIsDecsn" to "전환사채권 발행결정",
                "bdwtIsDecsn" to "신주인수권부사채권 발행결정",
                "exbdIsDecsn" to "교환사채권 발행결정",
                "tsstkAqDecsn" to "자기주식 취득 결정",
                "tsstkDpDecsn" to "자기주식 처분 결정",
                "bsnSp" to "영업정지",
                "ctrcvsBgrq" to "회생절차 개시신청",
                "dfOcr" to "부도발생",
                "lwstLg" to "소송 등의 제기",
                "cmpMgDecsn" to "회사합병 결정",
                "cmpDvDecsn" to "회사분할 결정",
                "cashDvdnDecsn" to "현금·현물배당 결정(이름 추정)",
            )
    }
}
