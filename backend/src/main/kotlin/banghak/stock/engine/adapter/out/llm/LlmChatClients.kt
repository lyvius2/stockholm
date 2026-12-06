package banghak.stock.engine.adapter.out.llm

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Url

/**
 * 대화 한 마디의 전송 모양.
 * 세 제공자가 같음.
 */
data class WireMessage(val role: String = "", val content: String? = null)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class AnthropicMessagesRequest(
    val model: String,
    @JsonProperty("max_tokens") val maxTokens: Int,
    val messages: List<WireMessage>,
    val system: String? = null,
)

data class AnthropicMessagesResponse(
    val content: List<AnthropicBlock> = emptyList(),
    @JsonProperty("stop_reason") val stopReason: String? = null,
    val usage: AnthropicUsage = AnthropicUsage(),
)

data class AnthropicBlock(val type: String = "", val text: String? = null)

/** `input_tokens`에는 캐시에서 읽거나 캐시에 쓴 토큰이 들어 있지 않음. */
data class AnthropicUsage(
    @JsonProperty("input_tokens") val inputTokens: Int = 0,
    @JsonProperty("output_tokens") val outputTokens: Int = 0,
    @JsonProperty("cache_creation_input_tokens") val cacheCreationInputTokens: Int? = null,
    @JsonProperty("cache_read_input_tokens") val cacheReadInputTokens: Int? = null,
)

interface AnthropicMessagesClient {
    @POST("v1/messages")
    fun messages(
        @Header("x-api-key") apiKey: String,
        @Header("anthropic-version") version: String,
        @Body body: AnthropicMessagesRequest,
    ): Call<AnthropicMessagesResponse>
}

data class OpenAiChatRequest(val model: String, val messages: List<WireMessage>)

data class OpenAiChatResponse(
    val choices: List<OpenAiChoice> = emptyList(),
    val usage: OpenAiUsage = OpenAiUsage(),
)

data class OpenAiChoice(
    val message: OpenAiAnswer = OpenAiAnswer(),
    @JsonProperty("finish_reason") val finishReason: String? = null,
)

data class OpenAiAnswer(val content: String? = null, val refusal: String? = null)

/** `prompt_tokens`에는 캐시에서 읽은 토큰이 들어 있음. */
data class OpenAiUsage(
    @JsonProperty("prompt_tokens") val promptTokens: Int = 0,
    @JsonProperty("completion_tokens") val completionTokens: Int = 0,
    @JsonProperty("prompt_tokens_details") val promptDetails: OpenAiPromptDetails? = null,
)

data class OpenAiPromptDetails(@JsonProperty("cached_tokens") val cachedTokens: Int? = null)

interface OpenAiChatClient {
    @POST("v1/chat/completions")
    fun chat(
        @Header("Authorization") authorization: String,
        @Body body: OpenAiChatRequest,
    ): Call<OpenAiChatResponse>
}

data class OllamaChatRequest(
    val model: String,
    val messages: List<WireMessage>,
    val stream: Boolean = false,
)

data class OllamaChatResponse(
    val message: WireMessage = WireMessage(),
    @JsonProperty("done_reason") val doneReason: String? = null,
    @JsonProperty("prompt_eval_count") val promptEvalCount: Int = 0,
    @JsonProperty("prompt_eval_cached_count") val promptEvalCachedCount: Int? = null,
    @JsonProperty("eval_count") val evalCount: Int = 0,
)

interface OllamaChatClient {
    @POST fun chat(@Url url: String, @Body body: OllamaChatRequest): Call<OllamaChatResponse>
}
