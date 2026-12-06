package banghak.stock.engine.adapter.out.llm

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.error.LlmProviderException
import banghak.stock.core.domain.llm.LlmCompletion
import banghak.stock.core.domain.llm.LlmModel
import banghak.stock.core.domain.llm.LlmRequest
import banghak.stock.core.domain.llm.LlmRole
import banghak.stock.core.domain.llm.TokenUsage
import banghak.stock.core.port.LlmPort
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.shared.config.RuntimeProfiles
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component

/**
 * Anthropic 메시지 호출.
 * 시스템 글은 대화 밖의 `system` 필드로 보내고, 표본 추출 설정(temperature 등)은 이 API 버전이 받지 않아 보내지 않음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class AnthropicProvider(
    private val client: AnthropicMessagesClient,
    private val secrets: SecretReader,
) : LlmPort {
    override val provider = CredentialKind.ANTHROPIC

    @CircuitBreaker(name = "llm-anthropic", fallbackMethod = "unavailable")
    override fun complete(model: LlmModel, request: LlmRequest): LlmCompletion {
        val (system, dialogue) = request.messages.partition { it.role == LlmRole.SYSTEM }
        val body =
            AnthropicMessagesRequest(
                model = model.name,
                maxTokens = MAX_OUTPUT_TOKENS,
                messages = dialogue.map(LlmCalls::wire),
                system = system.joinToString("\n\n") { it.text }.ifEmpty { null },
            )
        val key = LlmCalls.credential(secrets, provider)
        val reply = LlmCalls.execute(client.messages(key, API_VERSION, body), request)
        if (reply.stopReason != END_TURN)
            throw LlmProviderException("LLM이 답을 끝내지 못했습니다(${reply.stopReason})")
        val text = reply.content.filter { it.type == TEXT }.joinToString("") { it.text.orEmpty() }
        return LlmCompletion(LlmCalls.answer(text), usage(reply.usage))
    }

    private fun unavailable(model: LlmModel, request: LlmRequest, cause: Throwable): LlmCompletion =
        LlmCalls.unavailable(cause)

    private fun usage(usage: AnthropicUsage): TokenUsage {
        val cached = usage.cacheReadInputTokens ?: 0
        val written = usage.cacheCreationInputTokens ?: 0
        return TokenUsage(usage.inputTokens + cached + written, usage.outputTokens, cached)
    }

    companion object {
        private const val API_VERSION = "2026-10-21"
        private const val END_TURN = "end_turn"
        private const val TEXT = "text"
        // 스트리밍 없이 받는 요청이 HTTP 시간 제한 안에 끝나도록 권장되는 상한
        private const val MAX_OUTPUT_TOKENS = 16_000
    }
}

/** OpenAI 대화 호출. */
@Component
@Profile(RuntimeProfiles.ENGINE)
class OpenAiProvider(private val client: OpenAiChatClient, private val secrets: SecretReader) :
    LlmPort {
    override val provider = CredentialKind.OPENAI

    @CircuitBreaker(name = "llm-openai", fallbackMethod = "unavailable")
    override fun complete(model: LlmModel, request: LlmRequest): LlmCompletion {
        val body = OpenAiChatRequest(model.name, request.messages.map(LlmCalls::wire))
        val authorization = BEARER + LlmCalls.credential(secrets, provider)
        val reply = LlmCalls.execute(client.chat(authorization, body), request)
        val choice = reply.choices.firstOrNull() ?: throw LlmProviderException("LLM 응답에 답이 없습니다")
        if (choice.finishReason != STOP || choice.message.refusal != null)
            throw LlmProviderException("LLM이 답을 끝내지 못했습니다(${choice.finishReason})")
        val usage = reply.usage
        return LlmCompletion(
            LlmCalls.answer(choice.message.content),
            TokenUsage(
                usage.promptTokens,
                usage.completionTokens,
                usage.promptDetails?.cachedTokens ?: 0,
            ),
        )
    }

    private fun unavailable(model: LlmModel, request: LlmRequest, cause: Throwable): LlmCompletion =
        LlmCalls.unavailable(cause)

    companion object {
        private const val BEARER = "Bearer "
        private const val STOP = "stop"
    }
}

/**
 * 로컬 Ollama 대화 호출.
 * 등록된 값은 키가 아니라 서버 주소이며, 요청이 이 컴퓨터 밖으로 나가지 않음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class OllamaProvider(private val client: OllamaChatClient, private val secrets: SecretReader) :
    LlmPort {
    override val provider = CredentialKind.OLLAMA

    @CircuitBreaker(name = "llm-ollama", fallbackMethod = "unavailable")
    override fun complete(model: LlmModel, request: LlmRequest): LlmCompletion {
        val address = LlmCalls.credential(secrets, provider).trim().trimEnd('/')
        val body = OllamaChatRequest(model.name, request.messages.map(LlmCalls::wire))
        val reply = LlmCalls.execute(client.chat("$address/$CHAT_PATH", body), request)
        if (reply.doneReason != STOP)
            throw LlmProviderException("LLM이 답을 끝내지 못했습니다(${reply.doneReason})")
        return LlmCompletion(
            LlmCalls.answer(reply.message.content),
            TokenUsage(reply.promptEvalCount, reply.evalCount, reply.promptEvalCachedCount ?: 0),
        )
    }

    private fun unavailable(model: LlmModel, request: LlmRequest, cause: Throwable): LlmCompletion =
        LlmCalls.unavailable(cause)

    companion object {
        private const val CHAT_PATH = "api/chat"
        private const val STOP = "stop"
    }
}
