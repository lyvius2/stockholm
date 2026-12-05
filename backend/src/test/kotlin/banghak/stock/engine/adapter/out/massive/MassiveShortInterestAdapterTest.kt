package banghak.stock.engine.adapter.out.massive

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.market.FreeFloat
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
import java.math.BigDecimal
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * Massive 공매도 잔고·유동 주식 읽기를 WireMock으로 검증함.
 * 실제 Massive는 부르지 않고, 공매도 잔고 응답은 학습 테스트가 남긴 엔비디아 표본을 씀.
 * 호출 사이 간격(13초)을 기다리지 않도록 테스트마다 한 번만 부름.
 */
class MassiveShortInterestAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val secrets = MemorySecretStore()
    private val nvidia = Symbol(Market.US, "NVDA")
    private lateinit var adapter: MassiveShortInterestAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        adapter = MassiveShortInterestAdapter(client(), MassiveGateway(secrets))
        secrets.put(
            SecretKey.shared(CredentialKind.MASSIVE.secretName("VALUE")),
            SecretValue.of("massive-key"),
        )
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("공매도 잔고는 결제일이 늦은 것부터 키를 헤더에 실어 묻고, 잔고·평균 거래량·상환 소요일을 읽음")
    fun readsReportsNewestFirst() {
        respond(
            SHORT_INTEREST,
            requireNotNull(javaClass.getResource("/wiremock/massive/short_interest_newest.json"))
                .readText(),
        )

        val reports = adapter.recentReports(nvidia, 3)

        assertThat(reports.map { it.settlementDate })
            .containsExactly(
                LocalDate.of(2026, 11, 13),
                LocalDate.of(2026, 10, 30),
                LocalDate.of(2026, 10, 15),
            )
        assertThat(reports.first().shares).isEqualByComparingTo("305326286")
        assertThat(reports.first().averageDailyVolume).isEqualByComparingTo("312384862")
        assertThat(reports.first().daysToCover).isEqualByComparingTo("1.0")
        server.verify(
            getRequestedFor(urlPathEqualTo(SHORT_INTEREST))
                .withQueryParam("ticker", equalTo("NVDA"))
                .withQueryParam("sort", equalTo("settlement_date.desc"))
                .withQueryParam("limit", equalTo("3"))
                .withHeader("Authorization", equalTo("Bearer massive-key"))
        )
    }

    @Test
    @DisplayName("결제일이나 잔고가 없는 줄은 버리고, 순서가 뒤섞여 와도 결제일이 늦은 순으로 돌려줌")
    fun dropsBrokenRowsAndSorts() {
        respond(
            SHORT_INTEREST,
            """{"results":[{"settlement_date":"2026-10-30","short_interest":5},
               {"settlement_date":null,"short_interest":7},{"settlement_date":"2026-11-13"},
               {"settlement_date":"2026-11-13","short_interest":9}]}""",
        )

        val reports = adapter.recentReports(nvidia, 4)

        assertThat(reports.map { it.shares.toInt() }).containsExactly(9, 5)
        assertThat(reports.first().daysToCover).isNull()
    }

    @Test
    @DisplayName("유동 주식은 기준일이 가장 늦은 값을 읽고, 출처에 없는 종목은 비움")
    fun readsFreeFloat() {
        respond(
            FLOAT,
            """{"results":[{"ticker":"NVDA","free_float":23150460000,"effective_date":"2026-09-23","free_float_percent":96.1}]}""",
        )

        assertThat(adapter.freeFloat(nvidia))
            .isEqualTo(FreeFloat(LocalDate.of(2026, 9, 23), BigDecimal("23150460000")))
    }

    @Test
    @DisplayName("유동 주식이 출처에 없으면 null을 돌려줌")
    fun freeFloatMissing() {
        respond(FLOAT, """{"results":[]}""")

        assertThat(adapter.freeFloat(nvidia)).isNull()
    }

    @Test
    @DisplayName("한도 초과(429)는 시세 없음으로 올림")
    fun rateLimited() {
        server.stubFor(get(urlPathEqualTo(SHORT_INTEREST)).willReturn(aResponse().withStatus(429)))

        assertThatThrownBy { adapter.recentReports(nvidia, 2) }
            .isInstanceOf(MarketDataUnavailableException::class.java)
            .hasMessageContaining("한도")
    }

    @Test
    @DisplayName("키가 없으면 Massive를 부르지 않고 키 없음으로 올림")
    fun missingKey() {
        val keyless = MassiveShortInterestAdapter(client(), MassiveGateway(MemorySecretStore()))

        assertThatThrownBy { keyless.recentReports(nvidia, 2) }
            .isInstanceOf(SecretMissingException::class.java)
        assertThat(server.allServeEvents).isEmpty()
    }

    private fun client() =
        ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(massiveBaseUrl = "http://127.0.0.1:${server.port()}/"),
                KftcProperties(),
            )
            .massiveShortInterestClient()

    private fun respond(path: String, body: String) {
        server.stubFor(
            get(urlPathEqualTo(path))
                .willReturn(
                    aResponse().withHeader("Content-Type", "application/json").withBody(body)
                )
        )
    }

    companion object {
        private const val SHORT_INTEREST = "/stocks/v1/short-interest"
        private const val FLOAT = "/stocks/vX/float"
    }
}
