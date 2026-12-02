package banghak.stock.engine.adapter.out.krx

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.market.KrxBoard
import banghak.stock.core.domain.market.KrxIndexFamily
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
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * KRX 일별 확정치 읽기를 WireMock으로 검증함.
 * 정상 응답은 학습 테스트가 남긴 실제 응답 표본을 씀.
 */
class KrxDailyAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val secrets = MemorySecretStore()
    private val key = SecretKey.shared(CredentialKind.KRX.secretName("VALUE"))
    private val day = LocalDate.of(2025, 1, 2)
    private lateinit var adapter: KrxDailyAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        val config =
            ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(krxBaseUrl = "http://127.0.0.1:${server.port()}/"),
                KftcProperties(),
            )
        adapter =
            KrxDailyAdapter(config.krxDailyTradeClient(), secrets, KrxProperties(Duration.ZERO))
        secrets.put(key, SecretValue.of("krx-key"))
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("주식 시세는 시장별 서비스에 기준일을 물어 숫자로 읽음")
    fun readsStockPrices() {
        serve("sto/stk_bydd_trd", fixture("stk_bydd_trd"))

        val first = adapter.stocks(KrxBoard.KOSPI, day).first()

        assertThat(first.code).isEqualTo("095570")
        assertThat(first.day).isEqualTo(day)
        assertThat(first.close).isEqualByComparingTo("4295")
        assertThat(first.tradedValue).isEqualByComparingTo("1166509215")
        assertThat(first.listedShares).isEqualByComparingTo("45252759")
        server.verify(
            postRequestedFor(urlPathEqualTo("/svc/apis/sto/stk_bydd_trd"))
                .withHeader("AUTH_KEY", equalTo("krx-key"))
                .withRequestBody(equalToJson("""{"basDd":"20250102"}"""))
        )
    }

    @Test
    @DisplayName("ETF는 순자산가치의 소수를 그대로 읽고, 지수는 값이 빈 항목을 없는 값으로 읽음")
    fun readsEtfAndIndexWithMissingValues() {
        serve("etp/etf_bydd_trd", fixture("etf_bydd_trd"))
        serve("idx/kospi_dd_trd", fixture("kospi_dd_trd"))

        val etf = adapter.etfs(day).first()
        val index = adapter.indexes(KrxIndexFamily.KOSPI, day).first()

        assertThat(etf.nav).isEqualTo(BigDecimal("107050.99"))
        assertThat(etf.indexName).isEqualTo("KIS 2025-08만기형 크레딧 A+이상 지수(총수익)")
        assertThat(etf.indexClose).isNull()
        assertThat(index.indexClass).isEqualTo("KOSPI")
        assertThat(index.name).isEqualTo("코스피 (외국주포함)")
        assertThat(index.close).isNull()
        assertThat(index.tradedValue).isEqualByComparingTo("6958648750080")
    }

    @Test
    @DisplayName("휴장일의 빈 응답은 빈 목록이고, 결측 표기(-)와 쉼표가 든 숫자도 받아 줌")
    fun emptyDayAndLenientNumbers() {
        serve("sto/ksq_bydd_trd", """{"OutBlock_1":[]}""")
        assertThat(adapter.stocks(KrxBoard.KOSDAQ, day)).isEmpty()

        serve(
            "sto/ksq_bydd_trd",
            """{"OutBlock_1":[{"ISU_CD":"035720","TDD_CLSPRC":"1,234","TDD_OPNPRC":"-","ACC_TRDVOL":""},{"ISU_CD":" "}]}""",
        )
        val row = adapter.stocks(KrxBoard.KOSDAQ, day).single()

        assertThat(row.close).isEqualByComparingTo("1234")
        assertThat(row.open).isNull()
        assertThat(row.volume).isNull()
    }

    @Test
    @DisplayName("HTTP 오류는 시세 받기 실패이고, 키가 없으면 KRX를 부르지 않음")
    fun failures() {
        server.stubFor(
            post(urlPathEqualTo("/svc/apis/etp/etf_bydd_trd"))
                .willReturn(aResponse().withStatus(401))
        )
        assertThatThrownBy { adapter.etfs(day) }
            .isInstanceOf(MarketDataUnavailableException::class.java)
            .hasMessageNotContaining("krx-key")

        secrets.delete(key)
        server.resetRequests()
        assertThatThrownBy { adapter.etfs(day) }.isInstanceOf(SecretMissingException::class.java)
        assertThat(server.allServeEvents).isEmpty()
    }

    private fun fixture(name: String): String =
        javaClass.getResource("/wiremock/krx/$name.json")!!.readText()

    private fun serve(service: String, body: String) {
        server.stubFor(
            post(urlPathEqualTo("/svc/apis/$service"))
                .willReturn(
                    aResponse().withHeader("Content-Type", "application/json").withBody(body)
                )
        )
    }
}
