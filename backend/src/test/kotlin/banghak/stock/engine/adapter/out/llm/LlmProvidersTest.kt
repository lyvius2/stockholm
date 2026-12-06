package banghak.stock.engine.adapter.out.llm

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.LlmProviderException
import banghak.stock.core.domain.llm.LlmMessage
import banghak.stock.core.domain.llm.LlmModel
import banghak.stock.core.domain.llm.LlmPurpose
import banghak.stock.core.domain.llm.LlmRequest
import banghak.stock.core.domain.llm.LlmRole
import banghak.stock.core.domain.llm.Sensitivity
import banghak.stock.core.domain.llm.TokenUsage
import banghak.stock.core.domain.trading.TradingFixtures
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
import com.github.tomakehurst.wiremock.client.WireMock.equalToJson
import com.github.tomakehurst.wiremock.client.WireMock.post
import com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 제공자 세 곳의 대화 호출을 WireMock으로 검증함.
 * 실제 제공자는 부르지 않음.
 * Ollama 응답은 학습 테스트가 남긴 표본이고, Anthropic·OpenAI 응답은 공식 문서의 모양대로 만든 것임.
 */
class LlmProvidersTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val secrets = MemorySecretStore()
    private lateinit var anthropic: AnthropicProvider
    private lateinit var openAi: OpenAiProvider
    private lateinit var ollama: OllamaProvider

    @BeforeEach
    fun setUp() {
        server.start()
        val base = "http://127.0.0.1:${server.port()}/"
        val config =
            ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(openaiBaseUrl = base, anthropicBaseUrl = base),
                KftcProperties(),
            )
        anthropic = AnthropicProvider(config.anthropicMessagesClient(), secrets)
        openAi = OpenAiProvider(config.openAiChatClient(), secrets)
        ollama = OllamaProvider(config.ollamaChatClient(), secrets)
        register(CredentialKind.ANTHROPIC, "anthropic-key")
        register(CredentialKind.OPENAI, "openai-key")
        register(CredentialKind.OLLAMA, base)
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("Anthropic: 키와 버전을 헤더에, 시스템 글을 대화 밖에 실어 보내고 글 블록만 이어 답으로 읽음")
    fun anthropicSendsSystemApartAndReadsTextBlocks() {
        respond(
            ANTHROPIC_PATH,
            """{"content":[{"type":"thinking","thinking":""},{"type":"text","text":"한국종합"},
               {"type":"text","text":"주가지수입니다."}],"stop_reason":"end_turn",
               "usage":{"input_tokens":20,"output_tokens":12,"cache_read_input_tokens":100,
               "cache_creation_input_tokens":5}}""",
        )

        val completion = anthropic.complete(model(CredentialKind.ANTHROPIC), request())

        assertThat(completion.text).isEqualTo("한국종합주가지수입니다.")
        assertThat(completion.usage).isEqualTo(TokenUsage(input = 125, output = 12, cached = 100))
        server.verify(
            postRequestedFor(urlPathEqualTo(ANTHROPIC_PATH))
                .withHeader("x-api-key", equalTo("anthropic-key"))
                .withHeader("anthropic-version", equalTo("2026-10-21"))
                .withRequestBody(
                    equalToJson(
                        """{"model":"test-model","max_tokens":16000,"system":"한 문장으로만 답합니다.",
                           "messages":[{"role":"user","content":"코스피가 무엇의 줄임말인지 알려 주세요."}]}"""
                    )
                )
        )
    }

    @Test
    @DisplayName("Anthropic: 거절하거나 길이 상한에서 잘린 답은 답으로 쓰지 않고 실패로 올림")
    fun anthropicRejectsUnfinishedAnswers() {
        respond(
            ANTHROPIC_PATH,
            """{"content":[{"type":"text","text":"잘린"}],"stop_reason":"max_tokens","usage":{}}""",
        )

        assertThatThrownBy { anthropic.complete(model(CredentialKind.ANTHROPIC), request()) }
            .isInstanceOf(LlmProviderException::class.java)
            .hasMessageContaining("max_tokens")
    }

    @Test
    @DisplayName("OpenAI: 키를 Bearer 헤더에, 시스템 글을 대화의 첫 마디로 보내고 캐시에서 읽은 토큰 수를 함께 읽음")
    fun openAiReadsAnswerAndCachedTokens() {
        respond(
            OPENAI_PATH,
            """{"choices":[{"index":0,"finish_reason":"stop","message":{"role":"assistant",
               "content":"한국종합주가지수입니다.","refusal":null}}],"usage":{"prompt_tokens":30,
               "completion_tokens":9,"total_tokens":39,"prompt_tokens_details":{"cached_tokens":16}}}""",
        )

        val completion = openAi.complete(model(CredentialKind.OPENAI), request())

        assertThat(completion.text).isEqualTo("한국종합주가지수입니다.")
        assertThat(completion.usage).isEqualTo(TokenUsage(input = 30, output = 9, cached = 16))
        server.verify(
            postRequestedFor(urlPathEqualTo(OPENAI_PATH))
                .withHeader("Authorization", equalTo("Bearer openai-key"))
                .withRequestBody(
                    equalToJson(
                        """{"model":"test-model","messages":[
                           {"role":"system","content":"한 문장으로만 답합니다."},
                           {"role":"user","content":"코스피가 무엇의 줄임말인지 알려 주세요."}]}"""
                    )
                )
        )
    }

    @Test
    @DisplayName("OpenAI: 길이 상한에서 잘렸거나 거절한 답은 실패로 올림")
    fun openAiRejectsUnfinishedAnswers() {
        respond(
            OPENAI_PATH,
            """{"choices":[{"finish_reason":"length","message":{"content":"잘린"}}],"usage":{}}""",
        )
        assertThatThrownBy { openAi.complete(model(CredentialKind.OPENAI), request()) }
            .isInstanceOf(LlmProviderException::class.java)

        respond(
            OPENAI_PATH,
            """{"choices":[{"finish_reason":"stop","message":{"content":null,"refusal":"거절"}}]}""",
        )
        assertThatThrownBy { openAi.complete(model(CredentialKind.OPENAI), request()) }
            .isInstanceOf(LlmProviderException::class.java)
    }

    @Test
    @DisplayName("Ollama: 등록된 주소로 스트리밍 없이 묻고 답과 토큰 수를 읽음")
    fun ollamaAsksRegisteredAddress() {
        respond(
            OLLAMA_PATH,
            requireNotNull(javaClass.getResource("/wiremock/llm/ollama_chat.json")).readText(),
        )

        val completion = ollama.complete(model(CredentialKind.OLLAMA), request())

        assertThat(completion.text).contains("코스피")
        assertThat(completion.usage).isEqualTo(TokenUsage(input = 74, output = 49, cached = 0))
        server.verify(
            postRequestedFor(urlPathEqualTo(OLLAMA_PATH))
                .withRequestBody(
                    equalToJson(
                        """{"model":"test-model","stream":false,"messages":[
                           {"role":"system","content":"한 문장으로만 답합니다."},
                           {"role":"user","content":"코스피가 무엇의 줄임말인지 알려 주세요."}]}"""
                    )
                )
        )
    }

    @Test
    @DisplayName("한도 초과(429)와 오류 응답은 본문을 싣지 않은 제공자 실패로 올림")
    fun errorsBecomeProviderFailures() {
        server.stubFor(post(urlPathEqualTo(ANTHROPIC_PATH)).willReturn(aResponse().withStatus(429)))
        assertThatThrownBy { anthropic.complete(model(CredentialKind.ANTHROPIC), request()) }
            .isInstanceOf(LlmProviderException::class.java)
            .hasMessageContaining("한도")

        server.stubFor(
            post(urlPathEqualTo(OPENAI_PATH))
                .willReturn(aResponse().withStatus(401).withBody("""{"error":"openai-key"}"""))
        )
        assertThatThrownBy { openAi.complete(model(CredentialKind.OPENAI), request()) }
            .isInstanceOf(LlmProviderException::class.java)
            .hasMessageContaining("401")
            .hasMessageNotContaining("openai-key")
    }

    @Test
    @DisplayName("목적의 대기 한도를 넘기면 답을 기다리지 않고 제공자 실패로 올림")
    fun timesOutAtPurposeBudget() {
        server.stubFor(
            post(urlPathEqualTo(OPENAI_PATH))
                .willReturn(aResponse().withFixedDelay(8_000).withBody("{}"))
        )

        assertThatThrownBy {
                openAi.complete(
                    model(CredentialKind.OPENAI),
                    request(LlmPurpose.SURGE_CATALYST_CHECK),
                )
            }
            .isInstanceOf(LlmProviderException::class.java)
            .hasMessageContaining("시간")
    }

    @Test
    @DisplayName("키가 없으면 제공자를 부르지 않고 제공자 실패로 올림")
    fun missingKey() {
        val keyless = AnthropicProvider(anthropicClient(), MemorySecretStore())

        assertThatThrownBy { keyless.complete(model(CredentialKind.ANTHROPIC), request()) }
            .isInstanceOf(LlmProviderException::class.java)
        assertThat(server.allServeEvents).isEmpty()
    }

    private fun anthropicClient() =
        ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(anthropicBaseUrl = "http://127.0.0.1:${server.port()}/"),
                KftcProperties(),
            )
            .anthropicMessagesClient()

    private fun register(kind: CredentialKind, value: String) =
        secrets.put(SecretKey.shared(kind.secretName("VALUE")), SecretValue.of(value))

    private fun model(provider: CredentialKind) = LlmModel(provider, "test-model")

    private fun request(purpose: LlmPurpose = LlmPurpose.DOCUMENT_DIGEST) =
        LlmRequest(
            TradingFixtures.user,
            purpose,
            listOf(
                LlmMessage(LlmRole.SYSTEM, "한 문장으로만 답합니다."),
                LlmMessage(LlmRole.USER, "코스피가 무엇의 줄임말인지 알려 주세요."),
            ),
            Sensitivity.PUBLIC,
            TradingFixtures.now,
        )

    private fun respond(path: String, body: String) {
        server.stubFor(
            post(urlPathEqualTo(path))
                .willReturn(
                    aResponse().withHeader("Content-Type", "application/json").withBody(body)
                )
        )
    }

    companion object {
        private const val ANTHROPIC_PATH = "/v1/messages"
        private const val OPENAI_PATH = "/v1/chat/completions"
        private const val OLLAMA_PATH = "/api/chat"
    }
}
