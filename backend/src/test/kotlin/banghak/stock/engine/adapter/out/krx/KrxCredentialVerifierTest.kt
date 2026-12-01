package banghak.stock.engine.adapter.out.krx

import banghak.stock.core.domain.account.CredentialCheck
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.support.VerifierStub
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class KrxCredentialVerifierTest {
    private val stub = VerifierStub()
    private lateinit var verifier: KrxCredentialVerifier
    private val marker = "MARKER-KRX-KEY-88hh"

    @BeforeAll
    fun start() {
        stub.start()
        verifier = KrxCredentialVerifier(stub.client())
    }

    @AfterAll fun stop() = stub.stop()

    @BeforeEach fun reset() = stub.reset()

    private fun respond(service: KrxService, status: Int, body: String = "{}") =
        stub.respond(
            post(urlPathEqualTo("/svc/apis/${service.group}/${service.path}"))
                .withHeader("AUTH_KEY", equalTo(marker))
                .withRequestBody(
                    equalToJson("""{"basDd":"${KrxCredentialVerifier.PROBE_TRADING_DAY}"}""")
                ),
            status,
            body,
        )

    private fun respondAll(status: Int, body: String = "{}") =
        KrxService.entries.forEach { respond(it, status, body) }

    private fun verify() = verifier.verify(mapOf("VALUE" to SecretValue.of(marker)))

    private val oneRow = """{"OutBlock_1":[{"BAS_DD":"20250102","ISU_CD":"005930"}]}"""

    @Test
    @DisplayName("여덟 서비스를 헤더 키와 JSON 기준일로 불러 행이 있으면 검증됨, 모두 빈 응답이면 일시 실패, 모두 401이면 거부")
    fun rowsDecide() {
        respondAll(200, oneRow)
        val ok = verify() as CredentialCheck.Ok
        assertThat(ok.detail)
            .containsEntry("rowCount", "8")
            .containsEntry("unavailableServices", "")
        respondAll(200, """{"OutBlock_1":[]}""")
        assertThat((verify() as CredentialCheck.Unreachable).reason).contains("자료를 돌려주지 않았습니다")
        respondAll(401, """{"respMsg":"Unauthorized Key"}""")
        assertThat((verify() as CredentialCheck.Rejected).reason).contains("Unauthorized Key")
    }

    @Test
    @DisplayName("이용 신청이 빠진 서비스가 있어도 나머지가 자료를 주면 검증되고, 빠진 서비스 이름을 남김")
    fun partialApprovalStillVerifies() {
        respondAll(200, oneRow)
        respond(KrxService.KOSPI_DAILY, 401)
        respond(KrxService.ETF_DAILY, 403)

        val ok = verify() as CredentialCheck.Ok

        assertThat(ok.detail)
            .containsEntry("rowCount", "6")
            .containsEntry("unavailableServices", "유가증권 일별매매정보, ETF 일별매매정보")
    }

    @Test
    @DisplayName("한도 초과·서버 오류를 만나면 나머지 서비스를 부르지 않고 일시 실패로 끝냄")
    fun stopsOnTransientFailure() {
        respondAll(200, oneRow)
        respond(KrxService.KOSDAQ_DAILY, 429)

        assertThat(verify()).isInstanceOf(CredentialCheck.Unreachable::class.java)
        assertThat(stub.server.allServeEvents).hasSize(2)
    }

    @Test
    @DisplayName("fallback 사유에는 키가 없음")
    fun fallbackHidesKey() {
        val check = verifier.unreachable(emptyMap(), RuntimeException(marker))
        assertThat((check as CredentialCheck.Unreachable).reason).doesNotContain(marker)
    }
}
