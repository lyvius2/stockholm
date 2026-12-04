package banghak.stock.engine.adapter.out.dart

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.market.DividendAmount
import banghak.stock.core.domain.market.DividendKind
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.port.DividendReceipt
import banghak.stock.core.port.DividendReceiptPage
import banghak.stock.core.port.DividendReceiptQuery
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
import java.math.BigDecimal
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
 * DART에서 배당 결정 공시를 찾고 원문을 읽는 것을 WireMock으로 검증함.
 * 실제 DART는 부르지 않고, 결산배당 원문은 학습 테스트가 남긴 실제 공시 두 건을 씀.
 * 분기배당 원문은 학습 테스트로 기록한 삼성전자 공시의 줄 모양을 옮긴 것임.
 */
class DartDividendAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val secrets = MemorySecretStore()
    private lateinit var adapter: DartDividendAdapter
    private val receipt = DividendReceipt("20261201900304", LocalDate.of(2026, 12, 1))
    private val query =
        DividendReceiptQuery("00126380", LocalDate.of(2020, 1, 1), LocalDate.of(2026, 12, 3))

    @BeforeEach
    fun setUp() {
        server.start()
        adapter = DartDividendAdapter(client(), secrets)
        secrets.put(
            SecretKey.shared(CredentialKind.DART.secretName("VALUE")),
            SecretValue.of("dart-key"),
        )
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("회사의 거래소 공시 한 쪽에서 현금·현물배당 결정만 고르고(정정 포함, 주식배당·자회사 배당·주주명부폐쇄 제외) 전체 쪽 수를 알려 줌")
    fun picksDividendDecisionsFromPage() {
        stubPage(
            2,
            """{"status":"000","total_count":104,"total_page":2,"list":[
                {"rcept_no":"20260730800001","rcept_dt":"20260730","report_nm":"현금ㆍ현물배당결정"},
                {"rcept_no":"20260701800001","rcept_dt":"20260701","report_nm":"주식배당결정"},
                {"rcept_no":"20260702800001","rcept_dt":"20260702","report_nm":"현금ㆍ현물배당결정(자회사의 주요경영사항)"},
                {"rcept_no":"20260703800001","rcept_dt":"20260703","report_nm":"현금ㆍ현물배당을위한주주명부폐쇄(기준일)결정"},
                {"rcept_no":"20260801800001","rcept_dt":"20260801","report_nm":"[기재정정]현금ㆍ현물배당결정"},
                {"rcept_no":"20260601800001","rcept_dt":"20260601","report_nm":"단일판매ㆍ공급계약체결"}]}""",
        )

        val page = adapter.receiptPage(query, 2)

        assertThat(page.receipts)
            .containsExactly(
                DividendReceipt("20260730800001", LocalDate.of(2026, 7, 30)),
                DividendReceipt("20260801800001", LocalDate.of(2026, 8, 1)),
            )
        assertThat(page.totalPages).isEqualTo(2)
        server.verify(
            getRequestedFor(urlPathEqualTo("/api/list.json"))
                .withQueryParam("crtfc_key", equalTo("dart-key"))
                .withQueryParam("corp_code", equalTo("00126380"))
                .withQueryParam("bgn_de", equalTo("20200101"))
                .withQueryParam("end_de", equalTo("20261203"))
                .withQueryParam("pblntf_ty", equalTo("I"))
                .withQueryParam("page_no", equalTo("2"))
                .withQueryParam("page_count", equalTo("100"))
        )
    }

    @Test
    @DisplayName("공시가 없으면(013) 빈 쪽이고, 오류 상태면 받지 못한 것으로 알림")
    fun noDataAndErrorStatus() {
        stubPage(1, """{"status":"013","message":"조회된 데이타가 없습니다."}""")
        assertThat(adapter.receiptPage(query, 1)).isEqualTo(DividendReceiptPage(emptyList(), 0))

        stubPage(1, """{"status":"020","message":"요청 제한을 초과하였습니다."}""")
        assertThatThrownBy { adapter.receiptPage(query, 1) }
            .isInstanceOf(DisclosureUnavailableException::class.java)
    }

    @Test
    @DisplayName("결산배당 원문에서 구분·배당기준일·보통주 배당금을 읽고, 비어 있는 지급 예정일과 종류주식 배당금은 null로 둠")
    fun readsYearEndDecision() {
        stubDocument(zipOf(fixture("20261201900304")))

        val decision = adapter.decision(receipt)

        assertThat(decision.kind).isEqualTo(DividendKind.YEAR_END)
        assertThat(decision.recordDate).isEqualTo(LocalDate.of(2026, 12, 31))
        assertThat(decision.payableOn).isNull()
        assertThat(decision.commonPerShare).isEqualTo(krw("600"))
        assertThat(decision.preferredPerShare).isNull()
        assertThat(decision.receiptNo).isEqualTo("20261201900304")
        assertThat(decision.receivedOn).isEqualTo(LocalDate.of(2026, 12, 1))
        server.verify(
            getRequestedFor(urlPathEqualTo("/api/document.xml"))
                .withQueryParam("crtfc_key", equalTo("dart-key"))
                .withQueryParam("rcept_no", equalTo("20261201900304"))
        )

        stubDocument(zipOf(fixture("20261202900073")))
        assertThat(adapter.decision(receipt).commonPerShare).isEqualTo(krw("900"))
    }

    @Test
    @DisplayName("분기배당 원문에서 지급 예정일과 종류주식 배당금까지 읽고, 옛 서식의 EUC-KR 원문도 같게 읽음")
    fun readsQuarterlyDecisionInBothEncodings() {
        listOf(Charsets.UTF_8, Charset.forName("EUC-KR")).forEach { charset ->
            stubDocument(zipOf(QUARTERLY_DOCUMENT.toByteArray(charset)))

            val decision = adapter.decision(receipt)

            assertThat(decision.kind).isEqualTo(DividendKind.QUARTERLY)
            assertThat(decision.recordDate).isEqualTo(LocalDate.of(2021, 9, 30))
            assertThat(decision.payableOn).isEqualTo(LocalDate.of(2021, 11, 17))
            assertThat(decision.commonPerShare).isEqualTo(krw("1361"))
            assertThat(decision.preferredPerShare).isEqualTo(krw("1362"))
        }
    }

    @Test
    @DisplayName("정정 공시처럼 같은 이름의 줄이 여럿이면 마지막(고친 서식) 줄을 읽음")
    fun readsLastRowWhenRepeated() {
        val corrected =
            QUARTERLY_DOCUMENT.replace(
                "</table>",
                "<tr><td>6. 배당기준일</td><td>2021-10-15</td></tr></table>",
            )
        stubDocument(zipOf(corrected.toByteArray()))

        assertThat(adapter.decision(receipt).recordDate).isEqualTo(LocalDate.of(2021, 10, 15))
    }

    @Test
    @DisplayName("원문 파일이 없으면(014) 읽지 못한 결정으로 돌려주고, 그 밖의 상태나 키 없음은 예외로 알림")
    fun missingDocumentAndFailures() {
        stubDocument("""<?xml version="1.0"?><result><status>014</status></result>""".toByteArray())
        val unreadable = adapter.decision(receipt)
        assertThat(unreadable.recordDate).isNull()
        assertThat(unreadable.commonPerShare).isNull()
        assertThat(unreadable.receiptNo).isEqualTo(receipt.receiptNo)

        stubDocument("""<?xml version="1.0"?><result><status>800</status></result>""".toByteArray())
        assertThatThrownBy { adapter.decision(receipt) }
            .isInstanceOf(DisclosureUnavailableException::class.java)
            .hasMessageContaining("800")

        assertThatThrownBy { DartDividendAdapter(client(), MemorySecretStore()).decision(receipt) }
            .isInstanceOf(SecretMissingException::class.java)
    }

    private fun client() =
        ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(dartBaseUrl = "http://127.0.0.1:${server.port()}/"),
                KftcProperties(),
            )
            .dartDividendClient()

    private fun stubPage(page: Int, body: String) {
        server.stubFor(
            get(urlPathEqualTo("/api/list.json"))
                .withQueryParam("page_no", equalTo(page.toString()))
                .willReturn(
                    aResponse().withHeader("Content-Type", "application/json").withBody(body)
                )
        )
    }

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

    private fun zipOf(document: ByteArray): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("document.xml"))
            zip.write(document)
            zip.closeEntry()
        }
        return bytes.toByteArray()
    }

    private fun fixture(receiptNo: String): ByteArray =
        javaClass.getResource("/wiremock/dart/document-dividend-$receiptNo.xml")!!.readBytes()

    private fun krw(amount: String) = DividendAmount(BigDecimal(amount), Currency.KRW)

    companion object {
        private val QUARTERLY_DOCUMENT =
            """
            <html><head><meta content="text/html; charset=euc-kr" http-equiv="Content-Type"></head>
            <body><table>
            <tr><td colspan="2">1. 배당구분</td><td>분기배당</td></tr>
            <tr><td colspan="2">2. 배당종류</td><td>현금배당</td></tr>
            <tr><td rowspan="2">3. 1주당 배당금(원)</td><td>보통주식</td><td>1,361</td></tr>
            <tr><td>종류주식</td><td>1,362</td></tr>
            <tr><td rowspan="2">4. 시가배당율(%)</td><td>보통주식</td><td>0.5</td></tr>
            <tr><td>종류주식</td><td>0.5</td></tr>
            <tr><td colspan="2">5. 배당금총액(원)</td><td>2,452,153,599,250</td></tr>
            <tr><td colspan="2">6. 배당기준일</td><td>2021-09-30</td></tr>
            <tr><td colspan="2">7. 배당금지급 예정일자</td><td>2021-11-17</td></tr>
            <tr><td colspan="2">8. 주주총회 개최여부</td><td>미개최</td></tr>
            </table>
            <table>
            <tr><td>종류주식명</td><td>종류주식구분</td><td>1주당 배당금(원)</td><td>시가배당율(%)</td></tr>
            <tr><td>삼성전자우</td><td>우선주</td><td>1,362</td><td>0.5</td></tr>
            </table></body></html>
            """
                .trimIndent()
    }
}
