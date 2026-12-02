package banghak.stock.engine.adapter.out.dart

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.DisclosurePage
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
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * DART 공시검색을 WireMock으로 검증함.
 * 실제 DART는 부르지 않고, 정상 응답은 학습 테스트가 남긴 표본을 씀.
 */
class DartDisclosureAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val secrets = MemorySecretStore()
    private val day = LocalDate.of(2026, 12, 1)
    private lateinit var adapter: DartDisclosureAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        val config =
            ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(dartBaseUrl = "http://127.0.0.1:${server.port()}/"),
                KftcProperties(),
            )
        adapter = DartDisclosureAdapter(config.dartDisclosureClient(), secrets)
        secrets.put(
            SecretKey.shared(CredentialKind.DART.secretName("VALUE")),
            SecretValue.of("dart-key"),
        )
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("기간과 쪽 번호를 그대로 묻고, 응답을 공시 목록과 전체 건수·쪽 수로 돌려줌")
    fun listsDisclosures() {
        respond(javaClass.getResource("/wiremock/dart/list.json")!!.readText())

        val page = adapter.list(day.minusDays(1), day, 2)

        assertThat(page.totalCount).isEqualTo(550)
        assertThat(page.totalPages).isEqualTo(6)
        assertThat(page.entries).hasSize(5)
        val first = page.entries.first()
        assertThat(first.receiptNo).isEqualTo("20261201900898")
        assertThat(first.symbol).isEqualTo(Symbol(Market.KR, "039200"))
        assertThat(first.receivedOn).isEqualTo(day)
        assertThat(first.normalizedName).isEqualTo("대표이사변경")
        server.verify(
            getRequestedFor(urlPathEqualTo("/api/list.json"))
                .withQueryParam("crtfc_key", equalTo("dart-key"))
                .withQueryParam("bgn_de", equalTo("20261130"))
                .withQueryParam("end_de", equalTo("20261201"))
                .withQueryParam("page_no", equalTo("2"))
                .withQueryParam("page_count", equalTo("100"))
        )
    }

    @Test
    @DisplayName("비상장 법인은 종목 없이 받고, 접수번호가 규격과 다른 줄은 버림")
    fun unlistedAndMalformedRows() {
        respond(
            """{"status":"000","message":"정상","total_count":2,"total_page":1,"list":[
            {"corp_code":"00000001","corp_name":"비상장","stock_code":"","report_nm":"감사보고서","rcept_no":"20261201000001","flr_nm":"회계법인","rcept_dt":"20261201","rm":""},
            {"corp_code":"00000002","corp_name":"깨진줄","stock_code":"005930","report_nm":"사업보고서","rcept_no":"bad","flr_nm":"x","rcept_dt":"20261201","rm":""}]}"""
        )

        val entries = adapter.list(day, day, 1).entries

        assertThat(entries.map { it.corpName }).containsExactly("비상장")
        assertThat(entries.single().symbol).isNull()
    }

    @Test
    @DisplayName("결과 없음(013)은 빈 쪽이고, 한도 초과·점검·키 거부는 공시 받기 실패임")
    fun statusCodes() {
        respond("""{"status":"013","message":"조회된 데이타가 없습니다."}""")
        assertThat(adapter.list(day, day, 1)).isEqualTo(DisclosurePage(emptyList(), 0, 0))

        listOf("020", "800", "010", "012", "901").forEach { status ->
            respond("""{"status":"$status","message":"오류"}""")
            assertThatThrownBy { adapter.list(day, day, 1) }
                .describedAs(status)
                .isInstanceOf(DisclosureUnavailableException::class.java)
                .hasMessageNotContaining("dart-key")
        }
    }

    @Test
    @DisplayName("키가 없으면 DART를 부르지 않고, HTTP 오류는 공시 받기 실패임")
    fun missingKeyAndHttpError() {
        server.stubFor(
            get(urlPathEqualTo("/api/list.json")).willReturn(aResponse().withStatus(503))
        )
        assertThatThrownBy { adapter.list(day, day, 1) }
            .isInstanceOf(DisclosureUnavailableException::class.java)

        secrets.delete(SecretKey.shared(CredentialKind.DART.secretName("VALUE")))
        server.resetRequests()
        assertThatThrownBy { adapter.list(day, day, 1) }
            .isInstanceOf(SecretMissingException::class.java)
        assertThat(server.allServeEvents).isEmpty()
    }

    private fun respond(body: String) {
        server.stubFor(
            get(urlPathEqualTo("/api/list.json"))
                .willReturn(
                    aResponse().withHeader("Content-Type", "application/json").withBody(body)
                )
        )
    }
}
