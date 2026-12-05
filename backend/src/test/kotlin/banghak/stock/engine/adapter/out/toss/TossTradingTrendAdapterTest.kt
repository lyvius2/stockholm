package banghak.stock.engine.adapter.out.toss

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.identity.Ulid
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.market.InvestorGroup
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.money.Percent
import banghak.stock.engine.config.ExternalEndpointProperties
import banghak.stock.engine.config.TossHttpConfig
import banghak.stock.shared.config.HttpProperties
import banghak.stock.shared.config.OkHttpConfig
import banghak.stock.shared.config.RetrofitFactory
import banghak.stock.support.MutableClock
import banghak.stock.support.fakes.MemorySecretStore
import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 토스 수급 어댑터를 WireMock과 학습 테스트 픽스처로 검증함.
 * 실제 토스로는 요청이 나가지 않음.
 */
class TossTradingTrendAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val at = Instant.parse("2026-12-05T00:00:00Z")
    private val user = UserId.from(Ulid.of(at, ByteArray(10)))
    private val samsung = Symbol(Market.KR, "005930")
    private lateinit var adapter: TossTradingTrendAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        val http = OkHttpConfig().okHttpClient(HttpProperties())
        val config =
            TossHttpConfig(
                RetrofitFactory(http),
                ExternalEndpointProperties(tossBaseUrl = "http://127.0.0.1:${server.port()}/"),
                http,
            )
        val clock = MutableClock(at)
        val secrets = MemorySecretStore()
        secrets.put(
            SecretKey.user(user, CredentialKind.TOSS.secretName("CLIENT_ID")),
            SecretValue.of("client-id-1"),
        )
        secrets.put(
            SecretKey.user(user, CredentialKind.TOSS.secretName("CLIENT_SECRET")),
            SecretValue.of("secret-1"),
        )
        val tokens = TossTokenCache(TossTokenIssuer(config.tossAuthClient(), secrets, clock), clock)
        adapter =
            TossTradingTrendAdapter(config.tossTradingTrendClient(tokens)) { TossCaller(user) }
        server.stubFor(
            post(urlPathEqualTo("/oauth2/token"))
                .willReturn(
                    json("""{"access_token":"tok-1","token_type":"Bearer","expires_in":86400}""")
                )
        )
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("네 조회를 날짜로 묶어 최신순 하루치 기록으로 만들고, 프로그램 순매수는 차익과 비차익을 더함")
    fun mergesFourSeriesByDate() {
        stubFixture(INVESTORS, "trading-trend-investors")
        stubFixture(SHORTS, "trading-trend-short")
        stubFixture(CREDITS, "trading-trend-credit")
        stubFixture(PROGRAMS, "trading-trend-program")

        val days = adapter.recent(samsung, 25)

        assertThat(days).hasSize(25)
        assertThat(days.map { it.date }).isSortedAccordingTo(Comparator.reverseOrder())
        val latest = days.first()
        assertThat(latest.date).isEqualTo(LocalDate.of(2026, 12, 4))
        assertThat(latest.isConfirmed).isTrue()
        assertThat(latest.netBuy.getValue(InvestorGroup.INDIVIDUAL)).isEqualByComparingTo("714660")
        assertThat(latest.netBuy.getValue(InvestorGroup.FOREIGNER)).isEqualByComparingTo("-2262327")
        assertThat(latest.netBuy.getValue(InvestorGroup.INSTITUTION))
            .isEqualByComparingTo("1753183")
        assertThat(latest.shortSellingRate).isEqualTo(Percent.ofRatio("0.02224"))
        assertThat(latest.marginBalance).isEqualByComparingTo("16461765")
        assertThat(latest.marginBalanceRate).isEqualTo(Percent.ofRatio("0.0027"))
        assertThat(latest.programNetBuy).isEqualByComparingTo("-963395")
        assertThat(latest.foreignHoldingRate).isNotNull()
        server.verify(
            getRequestedFor(urlPathEqualTo(INVESTORS))
                .withQueryParam("count", equalTo("25"))
                .withHeader("Authorization", equalTo("Bearer tok-1"))
        )
    }

    @Test
    @DisplayName("장중 잠정 기록은 개인과 외국인 보유를 비운 채 읽고, 다른 조회에만 있는 날짜도 기록으로 만듦")
    fun readsProvisionalRecord() {
        stub(
            INVESTORS,
            """{"result":{"nextUntil":null,"records":[{"date":"2026-12-07","updatedAt":"2026-12-07T14:35:08+09:00",
               "individual":null,"foreigner":{"buyVolume":"3","sellVolume":"1","netBuyVolume":"2"},
               "institution":{"buyVolume":"1","sellVolume":"4","netBuyVolume":"-3","breakdown":null},
               "otherCorporation":null,"foreignerHolding":null,"cfd":null}]}}""",
        )
        stub(
            SHORTS,
            """{"result":{"nextUntil":null,"records":[{"date":"2026-12-04","updatedAt":"2026-12-04T20:14:02+09:00",
               "shortSellingVolume":"5","shortSellingAmount":"9","shortSellingVolumeRate":null,"shortSellingAmountRate":null}]}}""",
        )
        stub(CREDITS, EMPTY)
        stub(PROGRAMS, EMPTY)

        val days = adapter.recent(samsung, 25)

        assertThat(days.map { it.date })
            .containsExactly(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 4))
        assertThat(days.first().isConfirmed).isFalse()
        assertThat(days.first().netBuy.keys)
            .containsExactlyInAnyOrder(InvestorGroup.FOREIGNER, InvestorGroup.INSTITUTION)
        assertThat(days.first().foreignHoldingRate).isNull()
        assertThat(days.last().netBuy).isEmpty()
        assertThat(days.last().shortSellingRate).isNull()
    }

    @Test
    @DisplayName("네 조회 가운데 하나라도 실패하면 일부만 채운 기록을 주지 않고 시세 없음으로 올림")
    fun failsAsAWholeWhenOneSeriesFails() {
        stubFixture(INVESTORS, "trading-trend-investors")
        stubFixture(SHORTS, "trading-trend-short")
        stubFixture(PROGRAMS, "trading-trend-program")
        server.stubFor(
            get(urlPathEqualTo(CREDITS))
                .willReturn(
                    json("""{"error":{"requestId":"r","code":"internal-error","message":"m"}}""")
                        .withStatus(500)
                )
        )

        assertThatThrownBy { adapter.recent(samsung, 25) }
            .isInstanceOf(MarketDataUnavailableException::class.java)
    }

    private fun stubFixture(path: String, name: String) =
        stub(
            path,
            requireNotNull(javaClass.getResource("/wiremock/toss/$name.json")) { "픽스처 없음: $name" }
                .readText(),
        )

    private fun stub(path: String, body: String) {
        server.stubFor(get(urlPathEqualTo(path)).willReturn(json(body)))
    }

    private fun json(body: String) =
        aResponse().withStatus(200).withHeader("Content-Type", "application/json").withBody(body)

    companion object {
        private const val STOCK = "/api/v1/stocks/005930"
        private const val INVESTORS = "$STOCK/investor-trading"
        private const val SHORTS = "$STOCK/short-selling"
        private const val CREDITS = "$STOCK/credit-trades"
        private const val PROGRAMS = "$STOCK/program-trades"
        private const val EMPTY = """{"result":{"nextUntil":null,"records":[]}}"""
    }
}
