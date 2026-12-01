package banghak.stock.engine.adapter.out.krx

import banghak.stock.core.domain.account.CredentialCheck
import banghak.stock.core.domain.account.CredentialFields
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.port.CredentialVerifier
import banghak.stock.engine.adapter.out.credential.CredentialChecks
import banghak.stock.engine.adapter.out.credential.RevealedSecrets.asString
import banghak.stock.shared.config.RuntimeProfiles
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path

data class KrxDailyRequest(val basDd: String)

/** 값은 전부 문자열이고 행 모양은 서비스마다 다르므로 검증은 행 수만 확인함. */
data class KrxOutBlock(
    @get:com.fasterxml.jackson.annotation.JsonProperty("OutBlock_1")
    val rows: List<Map<String, String>> = emptyList()
)

/**
 * KRX Open API는 모든 서비스가 같은 모양임.
 * `POST svc/apis/{그룹}/{서비스}`, 헤더 `AUTH_KEY`, 본문 `{"basDd":"YYYYMMDD"}`.
 *
 * TODO(학습 테스트로 확인): JSON 본문 POST가 되는지, GET 쿼리만 받는지(KRX_DESIGN 2장 [확인 필요])
 */
interface KrxDailyTradeClient {
    @POST("svc/apis/{group}/{service}")
    fun daily(
        @Header("AUTH_KEY") authKey: String,
        @Path("group") group: String,
        @Path("service") service: String,
        @Body request: KrxDailyRequest,
    ): Call<KrxOutBlock>
}

/** KRX는 서비스마다 따로 이용 신청을 받으므로 우리가 쓰는 여덟 서비스를 모두 확인함. */
enum class KrxService(val group: String, val path: String, val label: String) {
    KOSPI_DAILY("sto", "stk_bydd_trd", "유가증권 일별매매정보"),
    KOSDAQ_DAILY("sto", "ksq_bydd_trd", "코스닥 일별매매정보"),
    KOSPI_ISSUES("sto", "stk_isu_base_info", "유가증권 종목기본정보"),
    KOSDAQ_ISSUES("sto", "ksq_isu_base_info", "코스닥 종목기본정보"),
    ETF_DAILY("etp", "etf_bydd_trd", "ETF 일별매매정보"),
    KOSPI_INDEX("idx", "kospi_dd_trd", "KOSPI 시리즈 일별시세정보"),
    KOSDAQ_INDEX("idx", "kosdaq_dd_trd", "KOSDAQ 시리즈 일별시세정보"),
    KRX_INDEX("idx", "krx_dd_trd", "KRX 시리즈 일별시세정보"),
}

/**
 * 여덟 서비스를 한 날씩 불러 키를 확인함.
 * 하나라도 자료를 돌려주면 검증된 것으로 보고, 이용 신청이 빠진 서비스 이름은 `detail`에 남김.
 * 기준일은 달력 계산 없이 지난 거래일 하나를 상수로 고정함(일별 확정치는 2010년부터 제공).
 * 빈 응답은 키가 틀렸다는 증거가 아니라 기준일·전송 방식 문제일 수 있어 일시 실패로 처리함.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class KrxCredentialVerifier(private val client: KrxDailyTradeClient) : CredentialVerifier {
    override val kind = CredentialKind.KRX

    @CircuitBreaker(name = "krx-verify", fallbackMethod = "unreachable")
    override fun verify(fields: Map<String, SecretValue>): CredentialCheck {
        val authKey = asString(fields.getValue(CredentialFields.VALUE))
        val refused = mutableListOf<KrxService>()
        var firstRefusal: CredentialCheck? = null
        var rowCount = 0
        for (service in KrxService.entries) {
            val response =
                client
                    .daily(authKey, service.group, service.path, KrxDailyRequest(PROBE_TRADING_DAY))
                    .execute()
            if (response.isSuccessful) {
                rowCount += response.body()?.rows.orEmpty().size
                continue
            }
            val check = CredentialChecks.fromStatus(response)
            // 한도·서버 오류는 키와 무관하므로 나머지 서비스를 더 부르지 않음
            if (check !is CredentialCheck.Rejected) return check
            refused += service
            firstRefusal = firstRefusal ?: check
        }
        if (refused.size == KrxService.entries.size) return firstRefusal ?: REFUSED_EVERYWHERE
        if (rowCount == 0)
            return CredentialCheck.Unreachable("KRX가 자료를 돌려주지 않았습니다(기준일 $PROBE_TRADING_DAY)")
        return CredentialCheck.Ok(
            mapOf(
                "rowCount" to rowCount.toString(),
                "basDd" to PROBE_TRADING_DAY,
                "unavailableServices" to refused.joinToString(", ") { it.label },
            )
        )
    }

    fun unreachable(fields: Map<String, SecretValue>, cause: Throwable): CredentialCheck =
        CredentialChecks.unreachable(cause)

    companion object {
        // 2025-01-02(목)은 KRX 개장일임
        const val PROBE_TRADING_DAY = "20250102"
        private val REFUSED_EVERYWHERE = CredentialCheck.Rejected(CredentialChecks.REJECTED)
    }
}
