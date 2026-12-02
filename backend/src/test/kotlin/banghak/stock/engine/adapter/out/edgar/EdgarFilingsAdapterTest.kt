package banghak.stock.engine.adapter.out.edgar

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
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * SEC 제출 목록 읽기를 WireMock으로 검증함.
 * 실제 SEC는 부르지 않고, 응답은 학습 테스트가 남긴 표본을 씀.
 */
class EdgarFilingsAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val secrets = MemorySecretStore()
    private val key = SecretKey.shared(CredentialKind.SEC_CONTACT_EMAIL.secretName("VALUE"))
    private lateinit var adapter: EdgarFilingsAdapter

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
        adapter = EdgarFilingsAdapter(config.edgarSubmissionsClient(), EdgarUserAgent(secrets))
        secrets.put(key, SecretValue.of("admin@family.example"))
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("회사 번호로 제출 목록을 묻고, 같은 자리의 값끼리 묶어 서식·제출일·접수 시각·대표 문서를 돌려줌")
    fun readsRecentFilings() {
        respond(javaClass.getResource("/wiremock/edgar/submissions.json")!!.readText())

        val filings = adapter.recent("0000320193")

        val first = filings.first()
        assertThat(first.accessionNo).isEqualTo("0001140361-26-046128")
        assertThat(first.form).isEqualTo("4")
        assertThat(first.filedOn).isEqualTo(LocalDate.of(2026, 11, 30))
        assertThat(first.acceptedAt).isEqualTo(Instant.parse("2026-11-30T23:30:38Z"))
        assertThat(first.primaryDocument).isEqualTo("xslF345X06/form4.xml")
        assertThat(first.items).isEmpty()
        assertThat(filings[1].form).isEqualTo("144")
        server.verify(
            getRequestedFor(urlPathEqualTo("/submissions/CIK0000320193.json"))
                .withHeader("User-Agent", equalTo("Stockholm/0.1 (admin@family.example)"))
        )
    }

    @Test
    @DisplayName("8-K의 항목은 쉼표로 나눠 읽고, 제출일을 읽을 수 없는 줄은 버림")
    fun splitsItemsAndSkipsBrokenRows() {
        respond(
            """{"filings":{"recent":{
            "accessionNumber":["a-1","a-2"],"filingDate":["2026-12-02","어제"],
            "acceptanceDateTime":["2026-12-02T21:05:00.000Z",""],"form":["8-K","10-Q"],
            "items":["2.02,9.01",""],"primaryDocument":["doc.htm",""]}}}"""
        )

        val filings = adapter.recent("0001045810")

        assertThat(filings.single().items).containsExactly("2.02", "9.01")
    }

    @Test
    @DisplayName("연락처가 없으면 키 없음으로, SEC가 거절하면 받지 못한 것으로 알림")
    fun missingContactAndRejection() {
        server.stubFor(
            get(urlPathEqualTo("/submissions/CIK0001045810.json"))
                .willReturn(aResponse().withStatus(403))
        )
        assertThatThrownBy { adapter.recent("0001045810") }
            .isInstanceOf(DisclosureUnavailableException::class.java)

        secrets.delete(key)
        assertThatThrownBy { adapter.recent("0001045810") }
            .isInstanceOf(SecretMissingException::class.java)
    }

    private fun respond(body: String) {
        server.stubFor(
            get(
                    com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching(
                        "/submissions/CIK.*"
                    )
                )
                .willReturn(
                    aResponse().withHeader("Content-Type", "application/json").withBody(body)
                )
        )
    }
}
