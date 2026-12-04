package banghak.stock.engine.adapter.out.edgar

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.market.StatementBasis
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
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
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * SEC company facts에서 연간 재무제표를 뽑는 것을 WireMock으로 검증함.
 * 실제 SEC는 부르지 않고, 응답은 학습 테스트가 남긴 애플 표본(쓰는 태그의 연간 보고서 줄만)을 씀.
 */
class EdgarFinancialsAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val secrets = MemorySecretStore()
    private lateinit var adapter: EdgarFinancialsAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        adapter = EdgarFinancialsAdapter(client(), EdgarUserAgent(secrets))
        secrets.put(
            SecretKey.shared(CredentialKind.SEC_CONTACT_EMAIL.secretName("VALUE")),
            SecretValue.of("admin@family.example"),
        )
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("회계연도를 값의 기간 종료일로 가려 최근 세 해를 뽑고, 비교용으로 실린 앞선 해의 값과 섞지 않음")
    fun picksThreeFiscalYears() {
        respond(javaClass.getResource("/wiremock/edgar/companyfacts-aapl.json")!!.readText())

        val statements = adapter.annual("320193")!!

        assertThat(statements.years.map { it.year }).containsExactly(2026, 2025, 2024)
        assertThat(statements.basis).isEqualTo(StatementBasis.CONSOLIDATED)
        assertThat(statements.receiptNo).isEqualTo("0000320193-26-000026")
        val latest = statements.years.first()
        // 매출은 Revenues에 값이 없어 다음 후보 태그에서 읽음
        assertThat(latest.revenue).isEqualTo(usd("478834000000"))
        assertThat(latest.grossProfit).isEqualTo(usd("233602000000"))
        assertThat(latest.operatingIncome).isEqualTo(usd("158063000000"))
        assertThat(latest.netIncome).isEqualTo(usd("132175000000"))
        assertThat(latest.earningsPerShare).isEqualTo(usd("8.98"))
        assertThat(latest.assets).isEqualTo(usd("404548000000"))
        assertThat(latest.liabilities).isEqualTo(usd("292455000000"))
        assertThat(latest.equity).isEqualTo(usd("112093000000"))
        assertThat(statements.years[1].revenue).isEqualTo(usd("416161000000"))
        assertThat(statements.years[2].netIncome).isEqualTo(usd("93736000000"))
        // 회사 번호는 열 자리로 채워 묻고 연락처를 밝힘
        server.verify(
            getRequestedFor(urlPathEqualTo("/api/xbrl/companyfacts/CIK0000320193.json"))
                .withHeader("User-Agent", equalTo("Stockholm/0.1 (admin@family.example)"))
        )
    }

    @Test
    @DisplayName("부채총계를 따로 적지 않으면 부채와 자본 총계에서 자본을 빼고, 같은 값이 여러 보고서에 실리면 늦게 제출된 것을 쓰며 분기 값은 넣지 않음")
    fun fallbacksAndRestatements() {
        respond(
            """
            {"facts":{"dei":{"X":{"units":{"shares":[{"end":"2025-12-31","val":1}]}}},"us-gaap":{
              "NetIncomeLoss":{"units":{"USD":[
                {"start":"2025-01-01","end":"2025-12-31","val":100,"form":"10-K","filed":"2026-02-01","accn":"A-1"},
                {"start":"2025-01-01","end":"2025-12-31","val":110,"form":"10-K/A","filed":"2026-05-01","accn":"A-2"},
                {"start":"2025-10-01","end":"2025-12-31","val":30,"form":"10-K","filed":"2026-02-01","accn":"A-1"},
                {"start":"2025-01-01","end":"2025-09-30","val":70,"form":"10-Q","filed":"2025-11-01","accn":"Q-3"}]}},
              "StockholdersEquity":{"units":{"USD":[
                {"end":"2025-12-31","val":400,"form":"10-K","filed":"2026-02-01","accn":"A-1"},
                {"end":"2025-09-30","val":390,"form":"10-Q","filed":"2025-11-01","accn":"Q-3"}]}},
              "LiabilitiesAndStockholdersEquity":{"units":{"USD":[
                {"end":"2025-12-31","val":1000,"form":"10-K","filed":"2026-02-01","accn":"A-1"}]}},
              "Unused":{"units":{"USD":[{"end":"2025-12-31","val":9}]}}}}}
            """
                .trimIndent()
        )

        val statements = adapter.annual("0000000001")!!

        val year = statements.years.single()
        assertThat(year.year).isEqualTo(2025)
        assertThat(year.netIncome).isEqualTo(usd("110"))
        assertThat(year.equity).isEqualTo(usd("400"))
        assertThat(year.liabilities).isEqualTo(usd("600"))
        assertThat(year.revenue).isNull()
        assertThat(year.assets).isNull()
        assertThat(statements.receiptNo).isEqualTo("A-2")
    }

    @Test
    @DisplayName("연간 보고서 값이 없거나 자료가 없는 회사(404)는 null이고, 오류 응답이나 연락처 없음은 예외로 알림")
    fun missingAndFailures() {
        respond("""{"facts":{"us-gaap":{}}}""")
        assertThat(adapter.annual("0000000001")).isNull()

        server.resetAll()
        server.stubFor(
            get(urlPathEqualTo("/api/xbrl/companyfacts/CIK0000000001.json"))
                .willReturn(aResponse().withStatus(404))
        )
        assertThat(adapter.annual("0000000001")).isNull()

        server.resetAll()
        server.stubFor(
            get(urlPathEqualTo("/api/xbrl/companyfacts/CIK0000000001.json"))
                .willReturn(aResponse().withStatus(403))
        )
        assertThatThrownBy { adapter.annual("0000000001") }
            .isInstanceOf(DisclosureUnavailableException::class.java)

        assertThatThrownBy {
                EdgarFinancialsAdapter(client(), EdgarUserAgent(MemorySecretStore())).annual("1")
            }
            .isInstanceOf(SecretMissingException::class.java)
    }

    private fun client() =
        ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(secDataBaseUrl = "http://127.0.0.1:${server.port()}/"),
                KftcProperties(),
            )
            .edgarFactsClient()

    private fun respond(body: String) {
        server.resetAll()
        server.stubFor(
            get(
                    com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching(
                        "/api/xbrl/companyfacts/.*"
                    )
                )
                .willReturn(
                    aResponse().withHeader("Content-Type", "application/json").withBody(body)
                )
        )
    }

    private fun usd(amount: String) = Money.of(amount, Currency.USD)
}
