package banghak.stock.engine.adapter.out.edgar

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.knowledge.UsCompany
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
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
 * SEC 티커 파일 받기를 WireMock으로 검증함.
 * 정상 응답은 학습 테스트가 남긴 표본을 씀.
 */
class EdgarTickerAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val secrets = MemorySecretStore()
    private val key = SecretKey.shared(CredentialKind.SEC_CONTACT_EMAIL.secretName("VALUE"))
    private lateinit var adapter: EdgarTickerAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        val config =
            ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(secWwwBaseUrl = "http://127.0.0.1:${server.port()}/"),
                KftcProperties(),
            )
        adapter = EdgarTickerAdapter(config.edgarTickerClient(), EdgarUserAgent(secrets))
        secrets.put(key, SecretValue.of("admin@family.example"))
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("연락처를 붙인 User-Agent로 묻고, CIK를 10자리로 채워 티커마다 한 건으로 돌려줌")
    fun readsTickersWithContactUserAgent() {
        respond(javaClass.getResource("/wiremock/edgar/company_tickers.json")!!.readText())

        val companies = adapter.companies()

        assertThat(companies).hasSize(5)
        assertThat(companies.first())
            .isEqualTo(UsCompany("0000320193", Symbol(Market.US, "AAPL"), "Apple Inc."))
        server.verify(
            getRequestedFor(urlPathEqualTo("/files/company_tickers.json"))
                .withHeader("User-Agent", equalTo("Stockholm/0.1 (admin@family.example)"))
        )
    }

    @Test
    @DisplayName("우리 종목 형식에 맞지 않는 티커는 버리고, 소문자 티커는 대문자로 받음")
    fun dropsMalformedTickers() {
        respond(
            """{"0":{"cik_str":1,"ticker":"brk-b","title":"Berkshire"},
            "1":{"cik_str":2,"ticker":"WAY-TOO-LONG-TICKER","title":"Long"},
            "2":{"cik_str":3,"ticker":"OK","title":" "}}"""
        )

        assertThat(adapter.companies().map { it.symbol.code }).containsExactly("BRK-B")
    }

    @Test
    @DisplayName("SEC가 막으면(403) 받기 실패이고 사유에 이메일을 싣지 않으며, 연락처가 없으면 SEC를 부르지 않음")
    fun failures() {
        server.stubFor(
            get(urlPathEqualTo("/files/company_tickers.json"))
                .willReturn(aResponse().withStatus(403))
        )
        assertThatThrownBy { adapter.companies() }
            .isInstanceOf(DisclosureUnavailableException::class.java)
            .hasMessageNotContaining("family.example")

        secrets.delete(key)
        server.resetRequests()
        assertThatThrownBy { adapter.companies() }.isInstanceOf(SecretMissingException::class.java)
        assertThat(server.allServeEvents).isEmpty()
    }

    private fun respond(body: String) {
        server.stubFor(
            get(urlPathEqualTo("/files/company_tickers.json"))
                .willReturn(
                    aResponse().withHeader("Content-Type", "application/json").withBody(body)
                )
        )
    }
}
