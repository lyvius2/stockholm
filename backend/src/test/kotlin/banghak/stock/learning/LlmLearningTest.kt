package banghak.stock.learning

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * LLM 제공자 세 곳의 대화 호출 학습 테스트.
 * 모델 목록은 무료이고, 대화는 제공자마다 짧은 질문 한 번만 보냄(출력 상한을 낮게 둠).
 * 요청·응답의 모양과 토큰 수 필드, 잘못된 키의 오류 모양을 기록함.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LlmLearningTest : LearningTestSupport() {
    private val mapper = ObjectMapper()
    private val notes = LearningNotes("llm")
    private lateinit var client: OkHttpClient

    @BeforeAll
    fun prepare() {
        client = httpClient().newBuilder().readTimeout(java.time.Duration.ofSeconds(120)).build()
        notes.reset()
    }

    @Test
    @DisplayName("Anthropic: 모델 목록과 메시지 한 번의 응답 모양, 잘못된 키의 오류 모양을 기록함")
    fun anthropic() {
        val key = requireSecret("ANTHROPIC_API_KEY")
        val headers = mapOf("x-api-key" to key, "anthropic-version" to ANTHROPIC_VERSION)
        val models = get("$ANTHROPIC/v1/models?limit=100", headers)
        notes.finding("Anthropic 모델 목록: HTTP ${models.status}, ${ids(models.body.path("data"))}")

        val body =
            """{"model":"$ANTHROPIC_MODEL","max_tokens":1024,"output_config":{"effort":"low"},""" +
                """"system":"한 문장으로만 답합니다.","messages":[{"role":"user","content":"$QUESTION"}]}"""
        val reply = post("$ANTHROPIC/v1/messages", headers, body)
        record("Anthropic", reply)
        notes.saveFixture("anthropic_message.json", pretty(reply.body))
        val refused = post("$ANTHROPIC/v1/messages", headers + ("x-api-key" to "wrong"), body)
        notes.finding("Anthropic 잘못된 키: HTTP ${refused.status}, ${refused.body}")

        assertThat(reply.status).isEqualTo(200)
        assertThat(reply.body.path("content").any { it.path("type").asText() == "text" }).isTrue()
    }

    @Test
    @DisplayName("OpenAI: 모델 목록과 대화 한 번의 응답 모양, 잘못된 키의 오류 모양을 기록함")
    fun openAi() {
        val key = requireSecret("OPENAI_API_KEY")
        val headers = mapOf("Authorization" to "Bearer $key")
        val models = get("$OPENAI/v1/models", headers)
        val names = ids(models.body.path("data"))
        notes.finding("OpenAI 모델 목록: HTTP ${models.status}, $names")
        if (models.status != 200) notes.finding("OpenAI 모델 목록 오류: ${models.body}")
        val model =
            System.getenv("STOCKHOLM_TEST_OPENAI_MODEL")
                ?: names.filter { MINI_CHAT.matches(it) }.maxOrNull()
        assumeTrue(model != null, "대화에 쓸 OpenAI 모델을 고르지 못해 건너뜀")
        notes.finding("OpenAI 대화에 쓴 모델: $model")

        val body =
            """{"model":"$model","max_completion_tokens":1024,"messages":[""" +
                """{"role":"system","content":"한 문장으로만 답합니다."},{"role":"user","content":"$QUESTION"}]}"""
        val reply = post("$OPENAI/v1/chat/completions", headers, body)
        record("OpenAI", reply)
        notes.saveFixture("openai_chat.json", pretty(reply.body))
        val wrong = mapOf("Authorization" to "Bearer wrong")
        val refused = post("$OPENAI/v1/chat/completions", wrong, body)
        notes.finding("OpenAI 잘못된 키: HTTP ${refused.status}, ${refused.body}")

        assertThat(reply.status).isEqualTo(200)
        assertThat(reply.body.path("choices").first().path("message").path("content").asText())
            .isNotBlank()
    }

    @Test
    @DisplayName("Ollama: 설치된 모델과 대화 한 번의 응답 모양, 없는 모델의 오류 모양을 기록함")
    fun ollama() {
        val tags = runCatching { get("$OLLAMA/api/tags", emptyMap()) }.getOrNull()
        assumeTrue(tags != null && tags.status == 200, "Ollama가 떠 있지 않아 건너뜀")
        val names = requireNotNull(tags).body.path("models").map { it.path("name").asText() }
        notes.finding("Ollama 설치 모델: $names")
        val model = names.firstOrNull { !it.contains("bge") && !it.contains("embed") }
        assumeTrue(model != null, "대화에 쓸 Ollama 모델이 없어 건너뜀")

        val body =
            """{"model":"$model","stream":false,"messages":[""" +
                """{"role":"system","content":"한 문장으로만 답합니다."},{"role":"user","content":"$QUESTION"}]}"""
        val reply = post("$OLLAMA/api/chat", emptyMap(), body)
        record("Ollama($model)", reply)
        notes.saveFixture("ollama_chat.json", pretty(reply.body))
        val missing = post("$OLLAMA/api/chat", emptyMap(), body.replace("$model", "no-such-model"))
        notes.finding("Ollama 없는 모델: HTTP ${missing.status}, ${missing.body}")

        assertThat(reply.status).isEqualTo(200)
        assertThat(reply.body.path("message").path("content").asText()).isNotBlank()
    }

    private fun record(label: String, reply: Reply) {
        notes.finding("$label 대화: HTTP ${reply.status}, 최상위 ${names(reply.body)}")
        notes.finding("$label 사용량: ${reply.body.path("usage")}")
        notes.finding("$label 본문: ${reply.body}")
        notes.finding("$label 한도 헤더: ${reply.limitHeaders.ifEmpty { "없음" }}")
    }

    private fun ids(data: JsonNode): List<String> = data.map { it.path("id").asText() }

    private fun names(body: JsonNode): List<String> = body.fieldNames().asSequence().toList()

    private fun get(url: String, headers: Map<String, String>): Reply =
        execute(Request.Builder().url(url), headers)

    private fun post(url: String, headers: Map<String, String>, json: String): Reply =
        execute(Request.Builder().url(url).post(json.toRequestBody(JSON)), headers)

    private fun execute(builder: Request.Builder, headers: Map<String, String>): Reply {
        headers.forEach { (name, value) -> builder.header(name, value) }
        client.newCall(builder.build()).execute().use { response ->
            val body =
                runCatching { mapper.readTree(response.body.string()) }.getOrNull()
                    ?: mapper.createObjectNode()
            val limits =
                response.headers.names().filter { name ->
                    LIMIT_HINTS.any { name.contains(it, ignoreCase = true) }
                }
            return Reply(response.code, body, limits.map { "$it=${response.header(it)}" })
        }
    }

    private fun pretty(body: JsonNode): String =
        mapper.writerWithDefaultPrettyPrinter().writeValueAsString(body)

    private class Reply(val status: Int, val body: JsonNode, val limitHeaders: List<String>)

    companion object {
        private const val ANTHROPIC = "https://api.anthropic.com"
        private const val OPENAI = "https://api.openai.com"
        private const val OLLAMA = "http://127.0.0.1:11434"
        private const val ANTHROPIC_VERSION = "2026-10-21"
        private const val ANTHROPIC_MODEL = "claude-opus-5-5"
        private const val QUESTION = "코스피가 무엇의 줄임말인지 알려 주세요."
        private val JSON = "application/json".toMediaType()
        private val MINI_CHAT = Regex("""gpt-[\d.]+-mini""")
        private val LIMIT_HINTS = listOf("ratelimit", "retry")
    }
}
