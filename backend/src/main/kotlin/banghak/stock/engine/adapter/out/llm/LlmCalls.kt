package banghak.stock.engine.adapter.out.llm

import banghak.stock.core.domain.account.CredentialFields
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.error.LlmProviderException
import banghak.stock.core.domain.llm.LlmMessage
import banghak.stock.core.domain.llm.LlmRequest
import banghak.stock.core.domain.llm.LlmRole
import banghak.stock.engine.adapter.out.credential.RevealedSecrets
import banghak.stock.engine.adapter.out.keychain.SecretReader
import java.io.IOException
import retrofit2.Call

/** 세 제공자의 어댑터가 함께 쓰는 호출·변환. */
internal object LlmCalls {
    private const val TOO_MANY_REQUESTS = 429

    /**
     * 제공자의 키(Ollama는 서버 주소)를 꺼냄.
     * 원본은 바로 지우고 HTTP 클라이언트에 넘길 사본만 돌려줌.
     */
    fun credential(secrets: SecretReader, kind: CredentialKind): String {
        val secret =
            secrets.read(SecretKey.shared(kind.secretName(CredentialFields.VALUE)))
                ?: throw LlmProviderException("$kind 키가 등록되어 있지 않습니다")
        try {
            return RevealedSecrets.asString(secret)
        } finally {
            secret.wipe()
        }
    }

    /**
     * 목적의 대기 한도 안에서 [call]을 실행하고 본문을 돌려줌.
     * 오류 응답의 본문은 요청 내용을 되풀이할 수 있어 예외에 싣지 않음.
     */
    fun <T : Any> execute(call: Call<T>, request: LlmRequest): T {
        call
            .timeout()
            .timeout(
                request.purpose.latencyBudget.toMillis(),
                java.util.concurrent.TimeUnit.MILLISECONDS,
            )
        val response =
            try {
                call.execute()
            } catch (e: IOException) {
                throw LlmProviderException("LLM 제공자에 연결하지 못했거나 시간이 초과되었습니다(${e::class.simpleName})")
            }
        if (response.code() == TOO_MANY_REQUESTS) throw LlmProviderException("LLM 호출 한도를 넘었습니다")
        if (!response.isSuccessful)
            throw LlmProviderException("LLM 제공자가 오류를 돌려주었습니다: HTTP ${response.code()}")
        return response.body() ?: throw LlmProviderException("LLM 응답이 비어 있습니다")
    }

    /** 서킷 fallback: 이미 제공자 실패면 그대로, 그 밖은 제공자 실패로 바꿈. */
    fun unavailable(cause: Throwable): Nothing =
        throw (cause as? LlmProviderException
            ?: LlmProviderException("LLM 제공자를 부르지 못했습니다(${cause::class.simpleName})"))

    fun wire(message: LlmMessage): WireMessage = WireMessage(roleName(message.role), message.text)

    fun answer(text: String?): String =
        text?.takeIf { it.isNotBlank() } ?: throw LlmProviderException("LLM이 빈 답을 돌려주었습니다")

    private fun roleName(role: LlmRole): String =
        when (role) {
            LlmRole.SYSTEM -> "system"
            LlmRole.USER -> "user"
            LlmRole.ASSISTANT -> "assistant"
        }
}
