package banghak.stock.engine.adapter.out.massive

import banghak.stock.core.domain.account.CredentialFields
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.shared.config.RuntimeProfiles
import banghak.stock.shared.util.CallPacer
import java.io.IOException
import java.time.Duration
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call

/**
 * Massive 호출이 함께 지나는 문.
 * 무료 등급의 분당 5회는 키 하나에 걸리므로 모든 Massive 어댑터가 호출 간격을 이곳 하나로 맞춤.
 * 키는 쿼리가 아니라 헤더로 보내 URL에 남지 않게 함.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class MassiveGateway(private val secrets: SecretReader) {
    private val pacer = CallPacer(MIN_INTERVAL)

    /**
     * 인증 헤더에 실을 값.
     * 키의 원본과 복사본은 바로 지움(Retrofit에 넘기는 String은 불변이라 지울 수 없음).
     *
     * @throws SecretMissingException Massive 키가 등록되어 있지 않으면 발생함
     */
    fun authorization(): String {
        val key =
            secrets.read(
                SecretKey.shared(CredentialKind.MASSIVE.secretName(CredentialFields.VALUE))
            ) ?: throw SecretMissingException("Massive 키가 등록되어 있지 않습니다")
        val revealed = key.reveal()
        try {
            return BEARER + String(revealed)
        } finally {
            revealed.fill(Char.MIN_VALUE)
            key.wipe()
        }
    }

    /**
     * 호출 간격을 맞춰 [call]을 실행하고 본문을 돌려줌.
     *
     * @throws MarketDataUnavailableException 연결하지 못했거나 한도 초과(429)·오류 응답을 받았으면 발생함
     */
    fun <T : Any> execute(call: Call<T>): T {
        pacer.await()
        val response =
            try {
                call.execute()
            } catch (e: IOException) {
                throw MarketDataUnavailableException("Massive에 연결하지 못했습니다(${e::class.simpleName})")
            }
        if (response.code() == TOO_MANY_REQUESTS)
            throw MarketDataUnavailableException("Massive 호출 한도를 넘었습니다. 1분 뒤 다시 열어 주세요")
        if (!response.isSuccessful)
            throw MarketDataUnavailableException("Massive가 오류를 돌려주었습니다: HTTP ${response.code()}")
        return response.body() ?: throw MarketDataUnavailableException("Massive 응답이 비어 있습니다")
    }

    companion object {
        private const val BEARER = "Bearer "
        private const val TOO_MANY_REQUESTS = 429
        // 무료 등급의 분당 5회에 맞춤
        private val MIN_INTERVAL: Duration = Duration.ofSeconds(13)

        /** 조회 fallback: 이미 도메인 예외면 그대로, 연결 실패 등은 시세 없음으로 바꿈. */
        fun unavailable(cause: Throwable): Nothing =
            throw (cause as? DomainException
                ?: MarketDataUnavailableException(
                    "Massive에 연결하지 못했습니다(${cause::class.simpleName})"
                ))
    }
}
