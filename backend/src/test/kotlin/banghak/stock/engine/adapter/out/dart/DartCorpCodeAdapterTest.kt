package banghak.stock.engine.adapter.out.dart

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.knowledge.KrCorp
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
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * DART 고유번호 파일 받기를 WireMock으로 검증함.
 * 실제 DART는 부르지 않음.
 */
class DartCorpCodeAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val secrets = MemorySecretStore()
    private val key = SecretKey.shared(CredentialKind.DART.secretName("VALUE"))
    private lateinit var adapter: DartCorpCodeAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        val config =
            ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(dartBaseUrl = "http://127.0.0.1:${server.port()}/"),
                KftcProperties(),
            )
        adapter = DartCorpCodeAdapter(config.dartCorpCodeClient(), secrets)
        secrets.put(key, SecretValue.of("dart-key"))
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("종목코드가 있는 법인만 읽고, 비상장 법인과 형식이 다른 줄은 버림")
    fun readsListedCorpsOnly() {
        respond(
            zipOf(
                row("00126380", "삼성전자", "SAMSUNG ELECTRONICS CO,.LTD", "005930", "20260301") +
                    row("00434003", "다코", "Daco corporation", " ", "20170630") +
                    row("1234", "번호가짧음", "Short", "000660", "20260101") +
                    row("00164779", "에스케이하이닉스", "SK hynix Inc.", "000660", "20260301")
            )
        )

        assertThat(adapter.listedCorps())
            .containsExactlyInAnyOrder(
                KrCorp(
                    "00126380",
                    Symbol(Market.KR, "005930"),
                    "삼성전자",
                    "SAMSUNG ELECTRONICS CO,.LTD",
                ),
                KrCorp("00164779", Symbol(Market.KR, "000660"), "에스케이하이닉스", "SK hynix Inc."),
            )
    }

    @Test
    @DisplayName("한 종목코드에 법인이 둘이면 가장 최근에 고쳐진 법인 하나만 돌려줌")
    fun keepsLatestCorpPerSymbol() {
        respond(
            zipOf(
                row("00000001", "옛 법인", "Old", "123450", "20190101") +
                    row("00000002", "새 법인", "New", "123450", "20260101")
            )
        )

        assertThat(adapter.listedCorps().map { it.corpCode }).containsExactly("00000002")
    }

    @Test
    @DisplayName("zip이 아닌 상태 문서가 오거나 HTTP 오류면 받기 실패이고, 키가 없으면 DART를 부르지 않음")
    fun failures() {
        respond(
            aResponse()
                .withBody("<result><status>010</status><message>등록되지 않은 키입니다.</message></result>")
        )
        assertThatThrownBy { adapter.listedCorps() }
            .isInstanceOf(DisclosureUnavailableException::class.java)
            .hasMessageNotContaining("dart-key")

        respond(aResponse().withStatus(503))
        assertThatThrownBy { adapter.listedCorps() }
            .isInstanceOf(DisclosureUnavailableException::class.java)

        secrets.delete(key)
        server.resetRequests()
        assertThatThrownBy { adapter.listedCorps() }
            .isInstanceOf(SecretMissingException::class.java)
        assertThat(server.allServeEvents).isEmpty()
    }

    private fun row(
        corpCode: String,
        name: String,
        englishName: String,
        stockCode: String,
        modified: String,
    ) =
        "<list><corp_code>$corpCode</corp_code><corp_name>$name</corp_name>" +
            "<corp_eng_name>$englishName</corp_eng_name><stock_code>$stockCode</stock_code>" +
            "<modify_date>$modified</modify_date></list>"

    private fun zipOf(rows: String): ResponseDefinitionBuilder {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("CORPCODE.xml"))
            zip.write(
                """<?xml version="1.0" encoding="UTF-8"?><result>$rows</result>""".toByteArray()
            )
            zip.closeEntry()
        }
        return aResponse().withBody(out.toByteArray())
    }

    private fun respond(response: ResponseDefinitionBuilder) {
        server.stubFor(get(urlPathEqualTo("/api/corpCode.xml")).willReturn(response))
    }
}
