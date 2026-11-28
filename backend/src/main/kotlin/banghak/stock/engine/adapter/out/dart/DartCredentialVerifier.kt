package banghak.stock.engine.adapter.out.dart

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

/**
 * 삼성전자 기업개황 1건으로 키를 확인함.
 * 키가 쿼리 문자열에 실리므로 예외 메시지(URL 포함)를 밖으로 내지 않음.
 * 상태 코드: 000 정상 · 010 미등록 키 · 011 사용 불가 키 · 012 접근 불가 IP · 020 한도 초과 · 800 점검 중.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class DartCredentialVerifier(private val client: DartCompanyClient) : CredentialVerifier {
    override val kind = CredentialKind.DART

    @CircuitBreaker(name = "dart-verify", fallbackMethod = "unreachable")
    override fun verify(fields: Map<String, SecretValue>): CredentialCheck {
        val response =
            client
                .company(asString(fields.getValue(CredentialFields.VALUE)), SAMSUNG_CORP_CODE)
                .execute()
        if (!response.isSuccessful)
            return CredentialCheck.Unreachable("서버가 HTTP ${response.code()}로 응답했습니다")
        return when (val status = response.body()?.status) {
            "000" -> CredentialCheck.Ok(mapOf("status" to status))
            "010",
            "011" -> CredentialCheck.Rejected("키가 틀렸거나 사용할 수 없습니다")
            "012" -> CredentialCheck.Rejected("허용되지 않은 IP에서 접속했습니다")
            "020" -> CredentialChecks.rateLimited()
            "800" -> CredentialCheck.Unreachable("DART가 점검 중입니다")
            else -> CredentialCheck.Unreachable("DART가 예상과 다른 상태를 돌려주었습니다: ${status ?: "없음"}")
        }
    }

    fun unreachable(fields: Map<String, SecretValue>, cause: Throwable): CredentialCheck =
        CredentialChecks.unreachable(cause)

    companion object {
        const val SAMSUNG_CORP_CODE = "00126380"
    }
}
