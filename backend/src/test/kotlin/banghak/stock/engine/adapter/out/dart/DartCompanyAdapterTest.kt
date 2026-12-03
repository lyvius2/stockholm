package banghak.stock.engine.adapter.out.dart

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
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
 * DART 기업개황에서 업종 코드를 읽는 것을 WireMock으로 검증함.
 * 실제 DART는 부르지 않고, 응답은 학습 테스트가 남긴 삼성전자 기업개황을 씀.
 */
class DartCompanyAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val secrets = MemorySecretStore()
    private lateinit var adapter: DartCompanyAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        adapter = DartCompanyAdapter(client(), secrets)
        secrets.put(
            SecretKey.shared(CredentialKind.DART.secretName("VALUE")),
            SecretValue.of("dart-key"),
        )
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("기업개황의 업종 코드를 돌려주고, 고유번호와 키로 물음")
    fun readsIndustryCode() {
        respond(javaClass.getResource("/wiremock/dart/company.json")!!.readText())

        assertThat(adapter.industryCodeOf("00126380")).isEqualTo("264")
        server.verify(
            getRequestedFor(urlPathEqualTo("/api/company.json"))
                .withQueryParam("crtfc_key", equalTo("dart-key"))
                .withQueryParam("corp_code", equalTo("00126380"))
        )
    }

    @Test
    @DisplayName("업종이 비어 있거나 기업개황이 없으면(013) 빈 문자열이고, 오류 상태나 키 없음은 예외로 알림")
    fun missingIndustryAndFailures() {
        respond("""{"status":"000","message":"정상","induty_code":""}""")
        assertThat(adapter.industryCodeOf("00126380")).isEmpty()

        respond("""{"status":"013","message":"조회된 데이타가 없습니다."}""")
        assertThat(adapter.industryCodeOf("00126380")).isEmpty()

        respond("""{"status":"020","message":"요청 제한을 초과하였습니다."}""")
        assertThatThrownBy { adapter.industryCodeOf("00126380") }
            .isInstanceOf(DisclosureUnavailableException::class.java)

        assertThatThrownBy {
                DartCompanyAdapter(client(), MemorySecretStore()).industryCodeOf("00126380")
            }
            .isInstanceOf(SecretMissingException::class.java)
    }

    private fun client() =
        ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(dartBaseUrl = "http://127.0.0.1:${server.port()}/"),
                KftcProperties(),
            )
            .dartCompanyClient()

    private fun respond(body: String) {
        server.resetAll()
        server.stubFor(
            get(urlPathEqualTo("/api/company.json"))
                .willReturn(
                    aResponse().withHeader("Content-Type", "application/json").withBody(body)
                )
        )
    }
}
