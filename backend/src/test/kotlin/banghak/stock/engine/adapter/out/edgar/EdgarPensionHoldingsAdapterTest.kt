package banghak.stock.engine.adapter.out.edgar

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.pension.PensionSource
import banghak.stock.engine.config.ExternalEndpointProperties
import banghak.stock.engine.config.ExternalHttpConfig
import banghak.stock.engine.config.KftcProperties
import banghak.stock.shared.config.HttpProperties
import banghak.stock.shared.config.OkHttpConfig
import banghak.stock.shared.config.RetrofitFactory
import banghak.stock.support.fakes.MemorySecretStore
import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 국민연금 13F 읽기를 WireMock으로 검증함.
 * 실제 SEC는 부르지 않음.
 */
class EdgarPensionHoldingsAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val secrets = MemorySecretStore()
    private val key = SecretKey.shared(CredentialKind.SEC_CONTACT_EMAIL.secretName("VALUE"))
    private val fetchedAt = Instant.parse("2026-11-13T00:00:00Z")
    private val folder = "/Archives/edgar/data/1608046/000119312526456954"
    private val dataset =
        PensionDataset(
            PensionSource.EDGAR_13F,
            "0001193125-26-456954",
            LocalDate.of(2026, 9, 30),
            LocalDate.of(2026, 11, 12),
            "13F-HR",
        )
    private lateinit var adapter: EdgarPensionHoldingsAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        val base = "http://127.0.0.1:${server.port()}/"
        val config =
            ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(secWwwBaseUrl = base, secDataBaseUrl = base),
                KftcProperties(),
            )
        adapter =
            EdgarPensionHoldingsAdapter(
                config.edgarSubmissionsClient(),
                config.edgarArchiveClient(),
                EdgarUserAgent(secrets),
            )
        secrets.put(key, SecretValue.of("admin@family.example"))
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("제출 목록에서 13F 보고서와 정정본만 골라 기준일·제출일과 함께 돌려줌")
    fun catalogPicks13FOnly() {
        json(
            "/submissions/CIK0001608046.json",
            """{"filings":{"recent":{
            "accessionNumber":["0001193125-26-456954","0001193125-26-400000","0001193125-26-300000","0001193125-26-200000"],
            "filingDate":["2026-11-12","2026-08-31","2026-08-20","2026-08-13"],
            "reportDate":["2026-09-30","2026-06-30","","2026-06-30"],
            "form":["13F-HR","N-PX","13F-HR","13F-HR/A"]}}}""",
        )

        val catalog = adapter.catalog()

        assertThat(catalog.map { it.datasetId })
            .containsExactly("0001193125-26-456954", "0001193125-26-200000")
        assertThat(catalog.first()).isEqualTo(dataset)
        assertThat(catalog.last().isAmendment).isTrue()
        server.verify(
            getRequestedFor(urlPathEqualTo("/submissions/CIK0001608046.json"))
                .withHeader("User-Agent", equalTo("Stockholm/0.1 (admin@family.example)"))
        )
    }

    @Test
    @DisplayName("문서 목록에서 정보표를 찾아 종목마다 합치고 평가액이 큰 순으로 순위를 매김")
    fun fetchReadsInformationTable() {
        json(
            "$folder/index.json",
            """{"directory":{"item":[{"name":"primary_doc.xml"},{"name":"60568.xml"},{"name":"x-index.html"}]}}""",
        )
        xml(
            "$folder/60568.xml",
            row("SLB LIMITED", "806857108", "125591049", "2577813", "SH") +
                row("APPLE INC", "037833100", "900000000", "3000000", "SH") +
                row("APPLE INC", "037833100", "100000000", "400000", "SH") +
                row("SOME BOND", "111111111", "5000", "5000", "PRN") +
                row("NO VALUE", "222222222", "", "1", "SH"),
        )

        val snapshot = adapter.fetch(dataset, fetchedAt)

        assertThat(snapshot.holdings.map { it.companyName })
            .containsExactly("APPLE INC", "SLB LIMITED", "SOME BOND")
        val apple = snapshot.holdings.first()
        assertThat(apple.rank).isEqualTo(1)
        assertThat(apple.valuation).isEqualTo(Money.of("1000000000", Currency.USD))
        assertThat(apple.shares).isEqualByComparingTo("3400000")
        assertThat(snapshot.holdings.last().shares).isNull()
        assertThat(snapshot.fetchedAt).isEqualTo(fetchedAt)
    }

    @Test
    @DisplayName("2023년 1월 3일 전에 낸 보고서의 평가액은 천 달러 단위라 천을 곱하고, 그날부터는 달러 그대로임")
    fun valueUnitBoundary() {
        json("$folder/index.json", """{"directory":{"item":[{"name":"infotable.xml"}]}}""")
        xml("$folder/infotable.xml", row("APPLE INC", "037833100", "1500", "10", "SH"))
        val old =
            dataset.copy(asOf = LocalDate.of(2022, 9, 30), publishedOn = LocalDate.of(2023, 1, 2))

        assertThat(adapter.fetch(old, fetchedAt).holdings.single().valuation.amount)
            .isEqualByComparingTo(BigDecimal("1500000"))
        assertThat(
                adapter
                    .fetch(old.copy(publishedOn = LocalDate.of(2023, 1, 3)), fetchedAt)
                    .holdings
                    .single()
                    .valuation
                    .amount
            )
            .isEqualByComparingTo(BigDecimal("1500"))
    }

    @Test
    @DisplayName("정보표에서 종목을 하나도 읽지 못하면 빈 자료를 돌려주지 않고 받기 실패로 알림")
    fun emptyTableIsFailure() {
        json(
            "$folder/index.json",
            """{"directory":{"item":[{"name":"primary_doc.xml"},{"name":"other.xml"}]}}""",
        )
        xml("$folder/other.xml", "<somethingElse>1</somethingElse>")

        assertThatThrownBy { adapter.fetch(dataset, fetchedAt) }
            .isInstanceOf(DisclosureUnavailableException::class.java)
    }

    @Test
    @DisplayName("정정 보고서는 머리 문서의 정정 유형이 전체 재제출일 때만 보유 전체로 보고, 종목 추가 정정은 부분 자료로 표시함")
    fun amendmentType() {
        val amended = dataset.copy(isAmendment = true)
        json(
            "$folder/index.json",
            """{"directory":{"item":[{"name":"primary_doc.xml"},{"name":"60568.xml"}]}}""",
        )
        xml("$folder/60568.xml", row("APPLE INC", "037833100", "1000", "10", "SH"))
        primaryDocument("RESTATEMENT")
        assertThat(adapter.fetch(amended, fetchedAt).isPartial).isFalse()

        primaryDocument("NEW HOLDINGS")
        assertThat(adapter.fetch(amended, fetchedAt).isPartial).isTrue()
        assertThat(adapter.fetch(dataset, fetchedAt).isPartial).isFalse()
    }

    @Test
    @DisplayName("주식 줄과 채권 액면 줄이 같은 종목으로 합쳐지면 평가액은 더하고 주식 수는 모르는 것으로 둠")
    fun mixedShareAndPrincipalRows() {
        json("$folder/index.json", """{"directory":{"item":[{"name":"60568.xml"}]}}""")
        xml(
            "$folder/60568.xml",
            row("APPLE INC", "037833100", "1000", "10", "SH") +
                row("APPLE INC", "037833100", "500", "500", "PRN"),
        )

        val holding = adapter.fetch(dataset, fetchedAt).holdings.single()

        assertThat(holding.valuation).isEqualTo(Money.of("1500", Currency.USD))
        assertThat(holding.shares).isNull()
    }

    @Test
    @DisplayName("연락처 이메일의 형식이 다르면 SEC를 부르지 않고, 사유에 그 값을 싣지 않음")
    fun malformedContactIsRejected() {
        secrets.put(key, SecretValue.of("admin@family.example\n"))

        assertThatThrownBy { adapter.catalog() }
            .isInstanceOf(SecretMissingException::class.java)
            .hasMessageNotContaining("family.example")
        assertThat(server.allServeEvents).isEmpty()
    }

    @Test
    @DisplayName("정보표가 없거나 SEC가 막으면 받기 실패이고, 연락처가 없으면 SEC를 부르지 않음")
    fun failures() {
        json("$folder/index.json", """{"directory":{"item":[{"name":"primary_doc.xml"}]}}""")
        assertThatThrownBy { adapter.fetch(dataset, fetchedAt) }
            .isInstanceOf(DisclosureUnavailableException::class.java)

        server.stubFor(
            get(urlPathEqualTo("/submissions/CIK0001608046.json"))
                .willReturn(aResponse().withStatus(403))
        )
        assertThatThrownBy { adapter.catalog() }
            .isInstanceOf(DisclosureUnavailableException::class.java)
            .hasMessageNotContaining("family.example")

        secrets.delete(key)
        server.resetRequests()
        assertThatThrownBy { adapter.catalog() }.isInstanceOf(SecretMissingException::class.java)
        assertThat(server.allServeEvents).isEmpty()
    }

    private fun primaryDocument(amendmentType: String) {
        server.stubFor(
            get(urlPathEqualTo("$folder/primary_doc.xml"))
                .willReturn(
                    aResponse()
                        .withBody(
                            "<edgarSubmission><isAmendment>true</isAmendment><amendmentInfo>" +
                                "<amendmentType>$amendmentType</amendmentType></amendmentInfo></edgarSubmission>"
                        )
                )
        )
    }

    private fun row(issuer: String, cusip: String, value: String, amount: String, type: String) =
        "<infoTable><nameOfIssuer>$issuer</nameOfIssuer><titleOfClass>COM</titleOfClass><cusip>$cusip</cusip>" +
            "<value>$value</value><shrsOrPrnAmt><sshPrnamt>$amount</sshPrnamt><sshPrnamtType>$type</sshPrnamtType>" +
            "</shrsOrPrnAmt><investmentDiscretion>SOLE</investmentDiscretion></infoTable>"

    private fun json(path: String, body: String) {
        server.stubFor(
            get(urlPathEqualTo(path))
                .willReturn(
                    aResponse().withHeader("Content-Type", "application/json").withBody(body)
                )
        )
    }

    private fun xml(path: String, rows: String) {
        val body =
            """<informationTable xmlns="http://www.sec.gov/edgar/document/thirteenf/informationtable">$rows</informationTable>"""
        server.stubFor(get(urlPathEqualTo(path)).willReturn(aResponse().withBody(body)))
    }
}
