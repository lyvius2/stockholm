package banghak.stock.engine.adapter.out.dart

import banghak.stock.core.domain.account.CredentialFields
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.port.CorpIndustryPort
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.shared.config.RuntimeProfiles
import banghak.stock.shared.util.CallPacer
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.io.IOException
import java.time.Duration
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component

/**
 * DART 기업개황에서 법인의 업종 코드(한국표준산업분류)를 읽음.
 * 상장 법인 전체를 한 번씩 물어야 하므로(약 4천 번) 호출 사이에 간격을 두어 분당 한도에 걸리지 않게 함.
 * 키가 쿼리에 실리므로 요청 주소를 로그·예외에 싣지 않음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class DartCompanyAdapter(
    private val client: DartCompanyClient,
    private val secrets: SecretReader,
) : CorpIndustryPort {
    private val pacer = CallPacer(MIN_INTERVAL)

    @CircuitBreaker(name = "dart", fallbackMethod = "industryCodeUnavailable")
    override fun industryCodeOf(corpCode: String): String {
        val key =
            secrets.read(SecretKey.shared(CredentialKind.DART.secretName(CredentialFields.VALUE)))
                ?: throw SecretMissingException("DART 키가 등록되어 있지 않습니다")
        pacer.await()
        // 쓰고 나면 원본과 복사본을 모두 지움.
        // Retrofit에 넘기는 String은 불변이라 지울 수 없음
        val revealed = key.reveal()
        val response =
            try {
                client.profile(String(revealed), corpCode).execute()
            } catch (e: IOException) {
                throw DisclosureUnavailableException("DART에 연결하지 못했습니다(${e::class.simpleName})")
            } finally {
                revealed.fill(Char.MIN_VALUE)
                key.wipe()
            }
        if (!response.isSuccessful)
            throw DisclosureUnavailableException("DART가 오류를 돌려주었습니다: HTTP ${response.code()}")
        val body = response.body() ?: throw DisclosureUnavailableException("DART 응답이 비어 있습니다")
        return when (body.status) {
            OK -> body.industryCode.trim()
            // 기업개황이 없는 법인은 업종이 없는 것으로 봄
            NO_DATA -> ""
            else -> throw DisclosureUnavailableException("DART가 예상과 다른 상태를 돌려주었습니다: ${body.status}")
        }
    }

    fun industryCodeUnavailable(corpCode: String, cause: Throwable): String =
        throw (cause as? DomainException
            ?: DisclosureUnavailableException("DART에 연결하지 못했습니다(${cause::class.simpleName})"))

    companion object {
        private const val OK = "000"
        private const val NO_DATA = "013"
        private val MIN_INTERVAL: Duration = Duration.ofMillis(300)
    }
}
