package banghak.stock.engine.adapter.out.dart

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
 * DART 전체 재무제표 받기를 WireMock으로 검증함.
 * 실제 DART는 부르지 않고, 응답은 학습 테스트가 남긴 제조·금융지주·보험 표본(2025 사업보고서, 연결)을 씀.
 */
class DartFinancialsAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val secrets = MemorySecretStore()
    private lateinit var adapter: DartFinancialsAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        val config =
            ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(dartBaseUrl = "http://127.0.0.1:${server.port()}/"),
                KftcProperties(),
            )
        adapter = DartFinancialsAdapter(config.dartFinancialsClient(), secrets)
        secrets.put(
            SecretKey.shared(CredentialKind.DART.secretName("VALUE")),
            SecretValue.of("dart-key"),
        )
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("제조업은 매출액·매출총이익·영업이익·순이익·주당이익과 자산·부채·자본을 3개년으로 뽑고, 사업보고서·연결로 물음")
    fun manufacturingStatements() {
        respond(fixture("manufacturing"))

        val statements = adapter.annual("00126380", 2025, StatementBasis.CONSOLIDATED)!!

        assertThat(statements.years.map { it.year }).containsExactly(2025, 2024, 2023)
        val latest = statements.years.first()
        assertThat(latest.revenue).isEqualTo(krw("333605938000000"))
        assertThat(latest.grossProfit).isEqualTo(krw("131370425000000"))
        assertThat(latest.operatingIncome).isEqualTo(krw("43601051000000"))
        assertThat(latest.netIncome).isEqualTo(krw("45206805000000"))
        assertThat(latest.earningsPerShare).isEqualTo(krw("6605"))
        assertThat(latest.assets).isEqualTo(krw("566942110000000"))
        assertThat(latest.liabilities).isEqualTo(krw("130621773000000"))
        assertThat(latest.equity).isEqualTo(krw("436320337000000"))
        assertThat(statements.years.last().operatingIncome).isEqualTo(krw("6566976000000"))
        assertThat(statements.basis).isEqualTo(StatementBasis.CONSOLIDATED)
        assertThat(statements.receiptNo).matches("\\d{14}")
        server.verify(
            getRequestedFor(urlPathEqualTo("/api/fnlttSinglAcntAll.json"))
                .withQueryParam("crtfc_key", equalTo("dart-key"))
                .withQueryParam("corp_code", equalTo("00126380"))
                .withQueryParam("bsns_year", equalTo("2025"))
                .withQueryParam("reprt_code", equalTo("11011"))
                .withQueryParam("fs_div", equalTo("CFS"))
        )
    }

    @Test
    @DisplayName("금융지주·보험은 매출액·매출총이익이 없고, 영업이익은 금융업 계정에서, 순이익·주당이익은 포괄손익계산서에서 뽑음")
    fun financialSectorStatements() {
        respond(fixture("bank-holding"))
        val bank = adapter.annual("00688996", 2025, StatementBasis.CONSOLIDATED)!!.years.first()
        respond(fixture("insurance"))
        val insurer = adapter.annual("00126256", 2025, StatementBasis.CONSOLIDATED)!!.years.first()

        assertThat(bank.revenue).isNull()
        assertThat(bank.grossProfit).isNull()
        assertThat(bank.operatingIncome).isEqualTo(krw("8517711000000"))
        assertThat(bank.netIncome).isEqualTo(krw("5840715000000"))
        assertThat(bank.earningsPerShare).isEqualTo(krw("15410"))
        assertThat(bank.equity).isEqualTo(krw("60829989000000"))
        assertThat(insurer.revenue).isNull()
        assertThat(insurer.operatingIncome).isEqualTo(krw("2580469000000"))
        assertThat(insurer.netIncome).isEqualTo(krw("2451515000000"))
        assertThat(insurer.liabilities).isEqualTo(krw("285850383000000"))
    }

    @Test
    @DisplayName("별도로 물으면 OFS로 묻고, 그 연도의 보고서가 없으면(013) null")
    fun separateBasisAndNoData() {
        respond("""{"status":"013","message":"조회된 데이타가 없습니다."}""")

        assertThat(adapter.annual("00126380", 2026, StatementBasis.SEPARATE)).isNull()
        server.verify(
            getRequestedFor(urlPathEqualTo("/api/fnlttSinglAcntAll.json"))
                .withQueryParam("fs_div", equalTo("OFS"))
        )
    }

    @Test
    @DisplayName("키가 없으면 키 없음으로, DART가 오류 상태를 주면 받지 못한 것으로 알림")
    fun missingKeyAndErrorStatus() {
        respond("""{"status":"020","message":"요청 제한을 초과하였습니다."}""")
        assertThatThrownBy { adapter.annual("00126380", 2025, StatementBasis.CONSOLIDATED) }
            .isInstanceOf(DisclosureUnavailableException::class.java)

        val empty =
            DartFinancialsAdapter(
                ExternalHttpConfig(
                        RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                        ExternalEndpointProperties(
                            dartBaseUrl = "http://127.0.0.1:${server.port()}/"
                        ),
                        KftcProperties(),
                    )
                    .dartFinancialsClient(),
                MemorySecretStore(),
            )
        assertThatThrownBy { empty.annual("00126380", 2025, StatementBasis.CONSOLIDATED) }
            .isInstanceOf(SecretMissingException::class.java)
    }

    private fun respond(body: String) {
        server.resetAll()
        server.stubFor(
            get(urlPathEqualTo("/api/fnlttSinglAcntAll.json"))
                .willReturn(
                    aResponse().withHeader("Content-Type", "application/json").withBody(body)
                )
        )
    }

    private fun fixture(label: String): String =
        javaClass.getResource("/wiremock/dart/fnlttSinglAcntAll-$label.json")!!.readText()

    private fun krw(amount: String) = Money.of(amount, Currency.KRW)
}
