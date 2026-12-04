package banghak.stock.engine.adapter.out.dart

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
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
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * DART 공시 원문을 받아 글로 푸는 것을 WireMock으로 검증함.
 * 실제 DART는 부르지 않음.
 */
class DartDocumentAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val secrets = MemorySecretStore()
    private lateinit var adapter: DartDocumentAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        adapter =
            DartDocumentAdapter(
                ExternalHttpConfig(
                        RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                        ExternalEndpointProperties(
                            dartBaseUrl = "http://127.0.0.1:${server.port()}/"
                        ),
                        KftcProperties(),
                    )
                    .dartDocumentClient(),
                secrets,
            )
        secrets.put(
            SecretKey.shared(CredentialKind.DART.secretName("VALUE")),
            SecretValue.of("dart-key"),
        )
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("접수번호와 키로 원문을 묻고, zip 안의 파일들을 차례로 풀어 절로 돌려줌(옛 서식의 EUC-KR 포함)")
    fun readsAllFilesInArchive() {
        stubDocument(
            zipOf(
                "<SECTION-1><TITLE>유상증자 결정</TITLE><P>신주 100주</P></SECTION-1>".toByteArray(),
                "<html><body><p>첨부 서류</p></body></html>".toByteArray(Charset.forName("EUC-KR")),
            )
        )

        val body = adapter.body(entry("주요사항보고서(유상증자결정)"))

        assertThat(body?.sections?.map { it.title to it.text })
            .containsExactly("유상증자 결정" to "신주 100주", "" to "첨부 서류")
        server.verify(
            getRequestedFor(urlPathEqualTo("/api/document.xml"))
                .withQueryParam("crtfc_key", equalTo("dart-key"))
                .withQueryParam("rcept_no", equalTo("20261204000001"))
        )
    }

    @Test
    @DisplayName("정기보고서는 숫자가 대부분인 표를 빼고, 수시공시는 같은 표를 그대로 둠")
    fun dropsNumericTablesOfPeriodicReports() {
        val rows = (1..6).joinToString("") { "<TR><TD>매출액</TD><TD>1$it</TD><TD>2$it</TD></TR>" }
        stubDocument(
            zipOf(
                "<SECTION-1><TITLE>II. 사업의 내용</TITLE><P>반도체</P><TABLE>$rows</TABLE></SECTION-1>"
                    .toByteArray()
            )
        )

        assertThat(adapter.body(entry("분기보고서 (2026.09)"))?.plainText()).doesNotContain("매출액")
        assertThat(adapter.body(entry("영업(잠정)실적(공정공시)"))?.plainText()).contains("매출액 | 11 | 21")
    }

    @Test
    @DisplayName("원문 파일이 없거나(014) 조회된 자료가 없다는(013) 상태면 본문 없음으로 돌려주고, 다른 상태나 HTTP 오류면 받지 못했다고 알림")
    fun missingFileAndFailures() {
        listOf("014", "013").forEach {
            stubDocument(status(it).toByteArray())
            assertThat(adapter.body(entry("주식소각결정"))).isNull()
        }

        stubDocument(status("020").toByteArray())
        assertThatThrownBy { adapter.body(entry("주식소각결정")) }
            .isInstanceOf(DisclosureUnavailableException::class.java)
            .hasMessageContaining("020")

        server.stubFor(
            get(urlPathEqualTo("/api/document.xml")).willReturn(aResponse().withStatus(500))
        )
        assertThatThrownBy { adapter.body(entry("주식소각결정")) }
            .isInstanceOf(DisclosureUnavailableException::class.java)
    }

    @Test
    @DisplayName("DART 키가 없으면 부르지 않고 키가 없다고 알림")
    fun requiresKey() {
        secrets.delete(SecretKey.shared(CredentialKind.DART.secretName("VALUE")))

        assertThatThrownBy { adapter.body(entry("주식소각결정")) }
            .isInstanceOf(SecretMissingException::class.java)
        assertThat(server.allServeEvents).isEmpty()
    }

    private fun entry(reportName: String) =
        KrDisclosureEntry(
            "20261204000001",
            "00126380",
            "삼성전자",
            Symbol(Market.KR, "005930"),
            reportName,
            "삼성전자",
            LocalDate.of(2026, 12, 4),
            "",
        )

    private fun status(code: String) =
        """<?xml version="1.0" encoding="UTF-8"?><result><status>$code</status><message>안내</message></result>"""

    private fun stubDocument(body: ByteArray) {
        server.stubFor(
            get(urlPathEqualTo("/api/document.xml"))
                .willReturn(
                    aResponse()
                        .withHeader("Content-Type", "application/x-msdownload;charset=UTF-8")
                        .withBody(body)
                )
        )
    }

    private fun zipOf(vararg files: ByteArray): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            files.forEachIndexed { index, file ->
                zip.putNextEntry(ZipEntry("2026120400000$index.xml"))
                zip.write(file)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
}
