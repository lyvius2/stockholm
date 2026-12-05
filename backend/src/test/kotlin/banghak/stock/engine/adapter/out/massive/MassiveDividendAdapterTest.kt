package banghak.stock.engine.adapter.out.massive

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.market.DividendAmount
import banghak.stock.core.domain.market.DividendKind
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.money.Currency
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
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * Massive 배당 내역 읽기를 WireMock으로 검증함.
 * 실제 Massive는 부르지 않고, 응답은 학습 테스트가 남긴 애플 표본을 씀.
 */
class MassiveDividendAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val secrets = MemorySecretStore()
    private val apple = Symbol(Market.US, "AAPL")
    private lateinit var adapter: MassiveDividendAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        adapter = MassiveDividendAdapter(client(), MassiveGateway(secrets))
        secrets.put(
            SecretKey.shared(CredentialKind.MASSIVE.secretName("VALUE")),
            SecretValue.of("massive-key"),
        )
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("배당락일이 늦은 것부터 100건을 키를 헤더에 실어 묻고, 날짜와 분할을 반영한 금액·주기를 읽음")
    fun readsDividends() {
        respond(javaClass.getResource("/wiremock/massive/dividends.json")!!.readText())

        val decisions = adapter.decisions(apple)

        val quarterly = decisions.first()
        assertThat(quarterly.recordDate).isEqualTo(LocalDate.of(2022, 11, 7))
        assertThat(quarterly.exDate).isEqualTo(LocalDate.of(2022, 11, 4))
        assertThat(quarterly.payableOn).isEqualTo(LocalDate.of(2022, 11, 10))
        assertThat(quarterly.receivedOn).isEqualTo(LocalDate.of(2022, 10, 27))
        assertThat(quarterly.kind).isEqualTo(DividendKind.QUARTERLY)
        assertThat(quarterly.commonPerShare).isEqualTo(usd("0.23"))
        assertThat(quarterly.preferredPerShare).isNull()
        // 주기를 모르는 옛 배당은 그 밖으로 두고, 금액은 뒤의 주식 분할을 반영한 값을 씀(2.65 → 0.094643)
        assertThat(decisions[1].kind).isEqualTo(DividendKind.OTHER)
        assertThat(decisions[1].commonPerShare).isEqualTo(usd("0.094643"))
        assertThat(decisions[2].commonPerShare).isEqualTo(usd("0.1425"))
        server.verify(
            getRequestedFor(urlPathEqualTo("/stocks/v1/dividends"))
                .withHeader("Authorization", equalTo("Bearer massive-key"))
                .withQueryParam("ticker", equalTo("AAPL"))
                .withQueryParam("sort", equalTo("ex_dividend_date.desc"))
                .withQueryParam("limit", equalTo("100"))
        )
    }

    @Test
    @DisplayName(
        "정해진 주기를 벗어난 배당은 특별배당으로, 월·반기·연 주기는 그대로 가리고, 기준일이 없으면 배당락일을 쓰며 달러가 아니거나 금액이 없는 줄은 버림"
    )
    fun kindsAndUnusableRows() {
        respond(
            """
            {"status":"OK","results":[
              {"id":"a","record_date":"2026-11-30","ex_dividend_date":"2026-11-30","pay_date":"2026-12-15","frequency":12,"cash_amount":0.274,"currency":"USD","distribution_type":"recurring"},
              {"id":"b","ex_dividend_date":"2026-06-01","frequency":4,"cash_amount":1.5,"currency":"USD","distribution_type":"special"},
              {"id":"c","record_date":"2026-05-01","frequency":2,"cash_amount":0.5,"currency":"USD","distribution_type":"recurring"},
              {"id":"d","record_date":"2026-04-01","frequency":1,"cash_amount":0.5,"currency":"USD","distribution_type":"recurring"},
              {"id":"e","record_date":"2026-03-01","frequency":4,"cash_amount":0.5,"currency":"CAD","distribution_type":"recurring"},
              {"id":"f","record_date":"2026-02-01","frequency":4,"currency":"USD","distribution_type":"recurring"},
              {"id":"g","frequency":4,"cash_amount":0.5,"currency":"USD","distribution_type":"recurring"}]}
            """
                .trimIndent()
        )

        val decisions = adapter.decisions(apple)

        assertThat(decisions.map { it.receiptNo to it.kind })
            .containsExactly(
                "a" to DividendKind.MONTHLY,
                "b" to DividendKind.SPECIAL,
                "c" to DividendKind.SEMIANNUAL,
                "d" to DividendKind.ANNUAL,
            )
        assertThat(decisions[1].recordDate).isEqualTo(LocalDate.of(2026, 6, 1))
        assertThat(decisions[1].payableOn).isNull()
        assertThat(decisions[2].exDate).isNull()
    }

    @Test
    @DisplayName("호출 한도를 넘으면(429) 잠시 뒤 다시 열라고 알리고, 다른 오류와 키 없음도 예외로 알림")
    fun rateLimitAndFailures() {
        server.stubFor(
            get(urlPathEqualTo("/stocks/v1/dividends")).willReturn(aResponse().withStatus(429))
        )
        assertThatThrownBy { adapter.decisions(apple) }
            .isInstanceOf(MarketDataUnavailableException::class.java)
            .hasMessageContaining("한도")

        assertThatThrownBy {
                MassiveDividendAdapter(client(), MassiveGateway(MemorySecretStore()))
                    .decisions(apple)
            }
            .isInstanceOf(SecretMissingException::class.java)
    }

    private fun client() =
        ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(massiveBaseUrl = "http://127.0.0.1:${server.port()}/"),
                KftcProperties(),
            )
            .massiveDividendClient()

    private fun respond(body: String) {
        server.resetAll()
        server.stubFor(
            get(urlPathEqualTo("/stocks/v1/dividends"))
                .willReturn(
                    aResponse().withHeader("Content-Type", "application/json").withBody(body)
                )
        )
    }

    private fun usd(amount: String) = DividendAmount(BigDecimal(amount), Currency.USD)
}
