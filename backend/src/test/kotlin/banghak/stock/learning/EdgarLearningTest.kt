package banghak.stock.learning

import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.guardrail.UsFilingClassifier
import banghak.stock.engine.adapter.out.edgar.EdgarArchiveClient
import banghak.stock.engine.adapter.out.edgar.EdgarFactsClient
import banghak.stock.engine.adapter.out.edgar.EdgarFilingsAdapter
import banghak.stock.engine.adapter.out.edgar.EdgarFinancialsAdapter
import banghak.stock.engine.adapter.out.edgar.EdgarPensionHoldingsAdapter
import banghak.stock.engine.adapter.out.edgar.EdgarSubmissionsClient
import banghak.stock.engine.adapter.out.edgar.EdgarTickerAdapter
import banghak.stock.engine.adapter.out.edgar.EdgarTickerClient
import banghak.stock.engine.adapter.out.edgar.EdgarUserAgent
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.shared.config.HttpProperties
import banghak.stock.shared.config.OkHttpConfig
import banghak.stock.shared.config.RetrofitFactory
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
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
 * SEC EDGAR 학습 테스트(키 없음, 읽기 전용).
 * SEC는 User-Agent에 연락처를 요구하므로 admin이 등록한 연락처 이메일을 넣어 부름.
 * 설계 때 연락처 없이 막혔던 www.sec.gov 계열(티커 파일·Archives·Atom 피드)과 조건부 요청 지원 여부, 국민연금 13F 정보표의 모양을 확인함.
 * 이메일은 어디에도 기록하지 않음.
 * 확인한 사실은 build/learning/edgar/findings.txt에 한 줄씩 남김.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class EdgarLearningTest : LearningTestSupport() {
    private val mapper = ObjectMapper()
    private lateinit var client: OkHttpClient
    private lateinit var userAgent: String

    @BeforeAll
    fun prepare() {
        userAgent = "Stockholm/learning (${requireSecret("SEC_CONTACT_EMAIL")})"
        client = httpClient()
        Files.createDirectories(findingsFile().parent)
        Files.deleteIfExists(findingsFile())
    }

    @Test
    @Order(1)
    @DisplayName("티커 파일: 연락처 User-Agent로 받아지고, 연락처가 없으면 어떻게 답하는지 기록함")
    fun companyTickers() {
        val reply = get("$WWW/files/company_tickers.json")
        val entries = reply.json().toList()
        finding(
            "company_tickers.json: HTTP ${reply.status}, ${reply.size}바이트, 회사 ${entries.size}, 첫 항목 ${entries.firstOrNull()}"
        )
        val anonymous = get("$WWW/files/company_tickers.json", userAgent = "Stockholm/learning")
        finding("company_tickers.json 연락처 없는 User-Agent: HTTP ${anonymous.status}")
        saveFixture(
            "company_tickers",
            mapper.createObjectNode().apply {
                entries.take(FIXTURE_ROWS).forEachIndexed { index, entry ->
                    set<JsonNode>(index.toString(), entry)
                }
            },
        )

        assertThat(reply.status).isEqualTo(200)
        assertThat(entries).isNotEmpty()
    }

    @Test
    @Order(2)
    @DisplayName("제출 목록: 필드와 조건부 요청(ETag·Last-Modified) 지원 여부를 기록함")
    fun submissions() {
        val url = "$DATA/submissions/CIK$APPLE.json"
        val reply = get(url)
        val recent = reply.json().path("filings").path("recent")
        finding(
            "submissions: HTTP ${reply.status}, ${reply.size}바이트, 최상위 ${reply.json().fieldNames().asSequence().toList()}"
        )
        finding(
            "submissions recent 열 ${recent.fieldNames().asSequence().toList()}, 건수 ${recent.path("accessionNumber").size()}"
        )
        finding(
            "submissions 캐시 헤더: ETag ${reply.header("ETag")}, Last-Modified ${reply.header("Last-Modified")}, Cache-Control ${reply.header("Cache-Control")}"
        )
        reply.header("ETag")?.let {
            finding("If-None-Match 재요청: HTTP ${get(url, "If-None-Match" to it).status}")
        }
        reply.header("Last-Modified")?.let {
            finding("If-Modified-Since 재요청: HTTP ${get(url, "If-Modified-Since" to it).status}")
        }
        saveFixture("submissions", trimmedSubmissions(reply.json()))

        assertThat(recent.path("accessionNumber").size()).isPositive()
    }

    @Test
    @Order(3)
    @DisplayName("재무 API: companyfacts·companyconcept·frames의 모양과 주요 태그 유무를 기록함")
    fun financialApis() {
        val facts = get("$DATA/api/xbrl/companyfacts/CIK$APPLE.json")
        val gaap = facts.json().path("facts").path("us-gaap")
        finding(
            "companyfacts: HTTP ${facts.status}, ${facts.size}바이트, 분류 ${facts.json().path("facts").fieldNames().asSequence().toList()}, us-gaap 태그 ${gaap.size()}"
        )
        KEY_TAGS.forEach { tag ->
            val units = gaap.path(tag).path("units")
            val unit = units.fieldNames().asSequence().firstOrNull()
            finding(
                "companyfacts $tag: 단위 ${units.fieldNames().asSequence().toList()}, 건수 ${unit?.let { units.path(it).size() } ?: 0}, 마지막 ${unit?.let { units.path(it).lastOrNull() }}"
            )
        }
        val concept = get("$DATA/api/xbrl/companyconcept/CIK$APPLE/us-gaap/NetIncomeLoss.json")
        finding(
            "companyconcept: HTTP ${concept.status}, 최상위 ${concept.json().fieldNames().asSequence().toList()}"
        )
        val frame = get("$DATA/api/xbrl/frames/us-gaap/NetIncomeLoss/USD/CY2024Q4.json")
        finding(
            "frames CY2024Q4: HTTP ${frame.status}, ${frame.size}바이트, 최상위 ${frame.json().fieldNames().asSequence().toList()}, 회사 ${frame.json().path("data").size()}, 첫 행 ${frame.json().path("data").firstOrNull()}"
        )
        saveFixture(
            "frames",
            (frame.json().deepCopy<ObjectNode>()).apply {
                putArray("data").addAll(frame.json().path("data").take(FIXTURE_ROWS))
            },
        )

        assertThat(gaap.size()).isPositive()
    }

    @Test
    @Order(4)
    @DisplayName("Archives: 접수 문서 목록과 원문이 연락처 User-Agent로 받아짐")
    fun archives() {
        val recent = get("$DATA/submissions/CIK$APPLE.json").json().path("filings").path("recent")
        val index =
            (0 until recent.path("form").size()).first {
                recent.path("form")[it].asText() == "10-K"
            }
        val accession = recent.path("accessionNumber")[index].asText().replace("-", "")
        val folder = "$WWW/Archives/edgar/data/${APPLE.trimStart('0')}/$accession"
        val listing = get("$folder/index.json")
        val items = listing.json().path("directory").path("item")
        finding(
            "Archives index.json: HTTP ${listing.status}, 항목 ${items.size()}, 첫 항목 ${items.firstOrNull()}"
        )
        val document = get("$folder/${recent.path("primaryDocument")[index].asText()}")
        finding(
            "원문(10-K 본문): HTTP ${document.status}, ${document.size}바이트, Content-Type ${document.header("Content-Type")}"
        )
        saveFixture(
            "archives_index",
            (listing.json().deepCopy<ObjectNode>()).apply {
                withObject("/directory").putArray("item").addAll(items.take(FIXTURE_ROWS))
            },
        )

        assertThat(listing.status).isEqualTo(200)
        assertThat(document.status).isEqualTo(200)
    }

    @Test
    @Order(5)
    @DisplayName("국민연금 13F: 최신 접수의 파일 이름과 정보표 XML의 모양·값 단위를 기록함")
    fun pension13F() {
        val recent = get("$DATA/submissions/CIK$NPS.json").json().path("filings").path("recent")
        val forms = recent.path("form").map { it.asText() }
        val index = forms.indexOfFirst { it == "13F-HR" }
        finding("국민연금 제출 서식 분포 ${forms.groupBy { it }.mapValues { it.value.size }}")
        finding(
            "최신 13F-HR: 제출 ${recent.path("filingDate")[index].asText()}, 기준 ${recent.path("reportDate")[index].asText()}, primaryDocument ${recent.path("primaryDocument")[index].asText()}"
        )
        val accession = recent.path("accessionNumber")[index].asText().replace("-", "")
        val folder = "$WWW/Archives/edgar/data/${NPS.trimStart('0')}/$accession"
        val items = get("$folder/index.json").json().path("directory").path("item")
        finding(
            "13F 접수 폴더 파일: ${items.map { "${it.path("name").asText()}(${it.path("size").asText()})" }}"
        )
        val tableName =
            items
                .map { it.path("name").asText() }
                .first { it.endsWith(".xml") && it != "primary_doc.xml" }
        val table = get("$folder/$tableName")
        val xml = table.text()
        finding(
            "정보표 $tableName: HTTP ${table.status}, ${table.size}바이트, 머리 ${xml.take(300).replace(Regex("\\s+"), " ")}"
        )
        finding(
            "정보표 항목 수 ${Regex("<(\\w+:)?infoTable>").findAll(xml).count()}, 첫 항목 ${Regex("<(\\w+:)?infoTable>.*?</(\\w+:)?infoTable>", RegexOption.DOT_MATCHES_ALL).find(xml)?.value?.replace(Regex("\\s+"), " ")}"
        )

        assertThat(index).isNotNegative()
        assertThat(table.status).isEqualTo(200)
    }

    @Test
    @Order(6)
    @DisplayName("전체 시장 최신 제출 Atom 피드가 받아지고 항목 모양을 기록함")
    fun currentFilingsFeed() {
        val feed = get("$WWW/cgi-bin/browse-edgar?action=getcurrent&type=8-K&count=10&output=atom")
        val xml = feed.text()
        finding(
            "Atom 피드: HTTP ${feed.status}, ${feed.size}바이트, 항목 ${Regex("<entry>").findAll(xml).count()}, 피드 갱신 ${Regex("<updated>(.*?)</updated>").find(xml)?.groupValues?.get(1)}"
        )
        finding(
            "Atom 첫 항목: ${Regex("<entry>.*?</entry>", RegexOption.DOT_MATCHES_ALL).find(xml)?.value?.replace(Regex("\\s+"), " ")?.take(700)}"
        )

        assertThat(feed.status).isEqualTo(200)
    }

    @Test
    @Order(7)
    @DisplayName("제품의 티커 어댑터가 실제 SEC 파일을 읽어 우리 종목 형식의 티커와 10자리 CIK를 돌려줌")
    fun productionAdapterReadsTickers() {
        val retrofit =
            RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties()))
                .create("$WWW/".toHttpUrl())
        val email = requireSecret("SEC_CONTACT_EMAIL")
        val adapter =
            EdgarTickerAdapter(
                retrofit.create(EdgarTickerClient::class.java),
                EdgarUserAgent(
                    object : SecretReader {
                        override fun read(key: SecretKey) = SecretValue.of(email)
                    }
                ),
            )
        Thread.sleep(CALL_GAP_MILLIS)

        val companies = adapter.companies()

        finding(
            "제품 티커 어댑터: 티커 ${companies.size}개, 회사 ${companies.map { it.cik }.distinct().size}개, 애플 ${companies.firstOrNull { it.symbol.code == "AAPL" }?.cik}"
        )
        assertThat(companies.first { it.symbol.code == "AAPL" }.cik).isEqualTo(APPLE)
        assertThat(companies.map { it.symbol }).doesNotHaveDuplicates()
    }

    @Test
    @Order(8)
    @DisplayName("제품의 13F 어댑터가 실제 제출 목록과 최신 정보표를 읽어 종목을 평가액 순으로 돌려줌")
    fun productionAdapterReadsPensionHoldings() {
        val factory = RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties()))
        val email = requireSecret("SEC_CONTACT_EMAIL")
        val agent =
            EdgarUserAgent(
                object : SecretReader {
                    override fun read(key: SecretKey) = SecretValue.of(email)
                }
            )
        val adapter =
            EdgarPensionHoldingsAdapter(
                factory.create("$DATA/".toHttpUrl()).create(EdgarSubmissionsClient::class.java),
                factory.create("$WWW/".toHttpUrl()).create(EdgarArchiveClient::class.java),
                agent,
            )

        val catalog = adapter.catalog()
        val latest = catalog.maxBy { it.asOf }
        val snapshot = adapter.fetch(latest, java.time.Instant.EPOCH)

        finding(
            "제품 13F 어댑터: 자료 ${catalog.size}건(정정 ${catalog.count { it.isAmendment }}), 최신 ${latest.asOf} 제출 ${latest.publishedOn}"
        )
        finding(
            "제품 13F 어댑터 최신 보유: 종목 ${snapshot.holdings.size}, 총 평가액 ${snapshot.totalValuation}, 상위 ${snapshot.holdings.take(3).map { "${it.companyName}=${it.valuation.amount.toPlainString()}/${it.shares?.toPlainString()}" }}"
        )
        assertThat(snapshot.holdings).isNotEmpty()
        assertThat(snapshot.holdings.map { it.cusip }).doesNotHaveDuplicates()
    }

    @Test
    @Order(20)
    @DisplayName("제품의 제출 목록 어댑터가 실제 애플 제출 목록을 읽어 서식별 건수와 분류·제목·원문 주소를 돌려줌")
    fun productionAdapterReadsFilings() {
        val factory = RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties()))
        val email = requireSecret("SEC_CONTACT_EMAIL")
        val adapter =
            EdgarFilingsAdapter(
                factory.create("$DATA/".toHttpUrl()).create(EdgarSubmissionsClient::class.java),
                EdgarUserAgent(
                    object : SecretReader {
                        override fun read(key: SecretKey) = SecretValue.of(email)
                    }
                ),
            )
        Thread.sleep(CALL_GAP_MILLIS)

        val filings = adapter.recent(APPLE)

        finding(
            "제품 제출 목록 어댑터: ${filings.size}건, 서식 ${filings.groupingBy { it.form }.eachCount().entries.sortedByDescending { it.value }.take(12)}"
        )
        finding(
            "제품 제출 목록 어댑터 분류: ${filings.groupingBy { UsFilingClassifier.classify(it) }.eachCount()}, 미분류 서식 ${filings.filter { UsFilingClassifier.classify(it).name == "UNCLASSIFIED" }.map { it.form }.distinct()}"
        )
        finding(
            "제품 제출 목록 어댑터 최근: ${filings.take(5).map { "${it.filedOn}/${it.title}/${it.items}/${it.urlOf(APPLE)}" }}"
        )
        assertThat(filings).isNotEmpty()
        assertThat(filings.map { it.filedOn }).isSortedAccordingTo(Comparator.reverseOrder())
    }

    @Test
    @Order(21)
    @DisplayName("제품의 재무 어댑터가 실제 company facts에서 제조·은행·1월 결산 회사의 연간 재무제표를 뽑고, 애플 자료를 픽스처로 남김")
    fun productionAdapterReadsAnnualFinancials() {
        val factory = RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties()))
        val email = requireSecret("SEC_CONTACT_EMAIL")
        val adapter =
            EdgarFinancialsAdapter(
                factory.create("$DATA/".toHttpUrl()).create(EdgarFactsClient::class.java),
                EdgarUserAgent(
                    object : SecretReader {
                        override fun read(key: SecretKey) = SecretValue.of(email)
                    }
                ),
            )
        FINANCIAL_SAMPLES.forEach { (label, cik) ->
            Thread.sleep(CALL_GAP_MILLIS)
            val statements = adapter.annual(cik)
            finding(
                "제품 재무 어댑터[$label]: 접수번호 ${statements?.receiptNo}, 연도 ${statements?.years?.map { it.year }}"
            )
            statements?.years?.forEach { year ->
                finding(
                    "  ${year.year}: 매출 ${year.revenue?.amount} 매출총이익 ${year.grossProfit?.amount} 영업이익 ${year.operatingIncome?.amount} " +
                        "순이익 ${year.netIncome?.amount} EPS ${year.earningsPerShare?.amount} 자산 ${year.assets?.amount} " +
                        "부채 ${year.liabilities?.amount} 자본 ${year.equity?.amount}"
                )
            }
            assertThat(statements?.years).isNotEmpty()
        }

        // 어댑터 테스트용 픽스처: 쓰는 태그의 연간 보고서 줄만 남김
        val facts = get("$DATA/api/xbrl/companyfacts/CIK$APPLE.json").json()
        val trimmed = mapper.createObjectNode()
        trimmed.put("cik", facts.path("cik").asLong())
        trimmed.put("entityName", facts.path("entityName").asText())
        val gaap = trimmed.putObject("facts").putObject("us-gaap")
        // 건너뛰어야 하는 다른 분류와 쓰지 않는 태그도 하나씩 남겨 흘려 읽기를 확인함
        trimmed
            .withObject("/facts")
            .putObject("dei")
            .putObject("EntityCommonStockSharesOutstanding")
        gaap.set<JsonNode>(
            "AccountsPayableCurrent",
            mapper.createObjectNode().put("label", "쓰지 않는 태그"),
        )
        FIXTURE_TAGS.forEach { tag ->
            val units = facts.path("facts").path("us-gaap").path(tag).path("units")
            if (units.isMissingNode) return@forEach
            val kept = gaap.putObject(tag).putObject("units")
            units.fieldNames().forEach { unit ->
                kept
                    .putArray(unit)
                    .addAll(
                        units.path(unit).filter {
                            it.path("form").asText().startsWith("10-K") &&
                                it.path("end").asText() >= FIXTURE_FROM
                        }
                    )
            }
        }
        saveFixture("companyfacts-aapl", trimmed)
    }

    @Test
    @Order(9)
    @DisplayName("국민연금 13F 정정 보고서의 머리 문서에서 정정 유형 표기를 기록함")
    fun amendmentTypeOfPensionFilings() {
        val recent = get("$DATA/submissions/CIK$NPS.json").json().path("filings").path("recent")
        val amended =
            (0 until recent.path("form").size()).filter {
                recent.path("form")[it].asText() == "13F-HR/A"
            }
        amended.forEach { index ->
            val accession = recent.path("accessionNumber")[index].asText().replace("-", "")
            val xml =
                get("$WWW/Archives/edgar/data/${NPS.trimStart('0')}/$accession/primary_doc.xml")
                    .text()
            finding(
                "13F-HR/A ${recent.path("reportDate")[index].asText()} 제출 ${recent.path("filingDate")[index].asText()}: " +
                    "${Regex("<(\\w+:)?(isAmendment|amendmentNo|amendmentType|confDeniedExpired)>[^<]*</").findAll(xml).map { it.value.dropLast(2) }.toList()}"
            )
        }

        assertThat(amended).isNotEmpty()
    }

    private fun get(
        url: String,
        vararg headers: Pair<String, String>,
        userAgent: String = this.userAgent,
    ): Reply {
        // SEC 공정 접근 정책은 초당 10회이므로 그보다 훨씬 느리게 부름
        Thread.sleep(CALL_GAP_MILLIS)
        val request = Request.Builder().url(url).header("User-Agent", userAgent)
        headers.forEach { (name, value) -> request.header(name, value) }
        client.newCall(request.build()).execute().use { response ->
            val bytes = response.body.bytes()
            return Reply(response.code, bytes, response.headers.toMultimap())
        }
    }

    private fun trimmedSubmissions(body: JsonNode): JsonNode {
        val copy = body.deepCopy<ObjectNode>()
        val recent = copy.withObject("/filings").withObject("/recent")
        recent.fieldNames().asSequence().toList().forEach { column ->
            recent
                .putArray(column)
                .addAll(body.path("filings").path("recent").path(column).take(FIXTURE_ROWS))
        }
        return copy
    }

    private fun finding(line: String) {
        Files.writeString(
            findingsFile(),
            line + "\n",
            StandardOpenOption.CREATE,
            StandardOpenOption.APPEND,
        )
    }

    // 커밋된 픽스처가 실행마다 바뀌지 않게 파일이 없을 때만 저장함.
    private fun saveFixture(name: String, body: JsonNode) {
        val dir = Path.of("src/test/resources/wiremock/edgar")
        Files.createDirectories(dir)
        val target = dir.resolve("$name.json")
        if (Files.exists(target)) return
        Files.writeString(target, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(body))
    }

    private fun findingsFile(): Path = Path.of("build/learning/edgar/findings.txt")

    private inner class Reply(
        val status: Int,
        private val bytes: ByteArray,
        private val headers: Map<String, List<String>>,
    ) {
        val size: Int = bytes.size

        fun text(): String = String(bytes, Charsets.UTF_8)

        fun json(): JsonNode =
            runCatching { mapper.readTree(bytes) }.getOrNull() ?: mapper.createObjectNode()

        fun header(name: String): String? = headers[name.lowercase()]?.firstOrNull()
    }

    companion object {
        private const val DATA = "https://data.sec.gov"
        private const val WWW = "https://www.sec.gov"
        private const val APPLE = "0000320193"
        private val FINANCIAL_SAMPLES =
            listOf(
                "애플(9월 결산)" to APPLE,
                "JP모건(은행)" to "0000019617",
                "엔비디아(1월 결산)" to "0001045810",
                "마이크로소프트(6월 결산)" to "0000789019",
            )
        private val FIXTURE_TAGS =
            listOf(
                "Revenues",
                "RevenueFromContractWithCustomerExcludingAssessedTax",
                "GrossProfit",
                "OperatingIncomeLoss",
                "NetIncomeLoss",
                "EarningsPerShareDiluted",
                "Assets",
                "Liabilities",
                "StockholdersEquity",
            )
        private const val FIXTURE_FROM = "2022-01-01"
        private const val NPS = "0001608046"
        private const val CALL_GAP_MILLIS = 500L
        private const val FIXTURE_ROWS = 5
        private val KEY_TAGS =
            listOf(
                "Revenues",
                "RevenueFromContractWithCustomerExcludingAssessedTax",
                "OperatingIncomeLoss",
                "NetIncomeLoss",
                "EarningsPerShareBasic",
                "StockholdersEquity",
                "Liabilities",
                "CommonStockDividendsPerShareDeclared",
            )
    }
}
