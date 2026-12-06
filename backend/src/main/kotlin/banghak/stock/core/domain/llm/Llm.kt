package banghak.stock.core.domain.llm

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.identity.UserId
import java.time.Duration
import java.time.Instant

/** admin의 LLM 경로 설정 화면이 목적을 묶어 보이는 단위. */
enum class LlmCategory {
    DEBATE,
    REPORT_DIGEST,
    TRADE_DECISION,
    RECOMMENDATION,
    TRANSLATION,
}

/**
 * LLM을 부르는 목적.
 * 부르는 쪽은 목적만 알고, 어느 제공자의 어느 모델로 갈지는 경로 설정이 정함.
 *
 * @property latencyBudget 한 제공자의 답을 기다리는 한도. 넘기면 그 제공자는 실패로 보고 다음 경로로 넘어감
 */
enum class LlmPurpose(val category: LlmCategory, val latencyBudget: Duration) {
    PERSONA_TURN(LlmCategory.DEBATE, Duration.ofSeconds(60)),
    DEBATE_MODERATOR(LlmCategory.DEBATE, Duration.ofSeconds(60)),
    STRUCTURED_EXTRACTION(LlmCategory.DEBATE, Duration.ofSeconds(15)),
    USER_CHAT(LlmCategory.DEBATE, Duration.ofSeconds(60)),
    RECOMMENDATION_ANALYSIS(LlmCategory.RECOMMENDATION, Duration.ofSeconds(60)),
    MARKET_REPORT(LlmCategory.REPORT_DIGEST, Duration.ofSeconds(120)),
    DOCUMENT_DIGEST(LlmCategory.REPORT_DIGEST, Duration.ofSeconds(20)),
    RETROSPECTIVE(LlmCategory.REPORT_DIGEST, Duration.ofSeconds(120)),
    SELL_DECISION(LlmCategory.TRADE_DECISION, Duration.ofSeconds(30)),
    // 급등 재료 확인은 늦으면 쓸모가 없어 가장 짧게 둠
    SURGE_CATALYST_CHECK(LlmCategory.TRADE_DECISION, Duration.ofSeconds(5)),
    TRANSLATE(LlmCategory.TRANSLATION, Duration.ofSeconds(10)),
}

/**
 * 요청에 든 자료의 등급.
 * [PERSONAL]은 보유 종목·수량·단가·매매 일지 같은 개인 자료가 든 요청임.
 */
enum class Sensitivity {
    PUBLIC,
    PERSONAL,
}

enum class LlmRole {
    SYSTEM,
    USER,
    ASSISTANT,
}

data class LlmMessage(val role: LlmRole, val text: String) {
    init {
        if (text.isBlank()) throw InvalidValueException("LLM에 보낼 글이 비어 있습니다")
    }
}

/**
 * LLM 요청 한 건.
 *
 * @property userId 요청한 사용자. 사용 기록과 개인 자료 전송 허용을 이 사용자로 따짐
 * @property asOf 요청에 든 자료의 기준 시점
 * @property personaId 페르소나 발언이면 그 페르소나. 페르소나마다 경로가 다를 수 있음
 */
data class LlmRequest(
    val userId: UserId,
    val purpose: LlmPurpose,
    val messages: List<LlmMessage>,
    val sensitivity: Sensitivity,
    val asOf: Instant,
    val personaId: String? = null,
) {
    init {
        if (messages.isEmpty()) throw InvalidValueException("LLM에 보낼 글이 없습니다")
    }
}

/** 제공자와 그 제공자의 모델 이름. */
data class LlmModel(val provider: CredentialKind, val name: String) {
    init {
        if (!provider.isLlm) throw InvalidValueException("LLM 제공자가 아닙니다: $provider")
        if (name.isBlank()) throw InvalidValueException("모델 이름이 비어 있습니다")
    }
}

/**
 * 한 번의 호출이 쓴 토큰 수.
 * [cached]는 [input] 가운데 제공자의 프롬프트 캐시에서 읽은 몫임.
 */
data class TokenUsage(val input: Int, val output: Int, val cached: Int = 0) {
    init {
        if (input < 0 || output < 0 || cached < 0) {
            throw InvalidValueException("토큰 수는 음수일 수 없습니다")
        }
    }

    companion object {
        val NONE = TokenUsage(0, 0)
    }
}

/** 제공자가 돌려준 답. */
data class LlmCompletion(val text: String, val usage: TokenUsage)

enum class RouteOutcome {
    SUCCEEDED,
    FAILED,
    /** 키가 검증되지 않았거나 이 설치에 그 제공자가 없어 부르지 않음. */
    PROVIDER_NOT_READY,
    /** 사용자가 이 제공자로 개인 자료를 보내도록 허용하지 않아 부르지 않음. */
    PERSONAL_DATA_BLOCKED,
}

/** 경로의 한 칸을 어떻게 지나갔는지. */
data class RouteAttempt(val model: LlmModel, val outcome: RouteOutcome)

/**
 * 경로를 따라 얻은 답.
 *
 * @property model 실제로 답한 모델
 * @property routeTrace 답을 얻기까지 거친 경로. 마지막 칸이 [model]임
 */
data class LlmResponse(
    val text: String,
    val model: LlmModel,
    val usage: TokenUsage,
    val latency: Duration,
    val routeTrace: List<RouteAttempt>,
)

/**
 * 제공자를 실제로 부른 기록 한 줄.
 * 프롬프트와 답의 내용은 담지 않음.
 */
data class LlmUsage(
    val userId: UserId,
    val purpose: LlmPurpose,
    val personaId: String?,
    val sensitivity: Sensitivity,
    val model: LlmModel,
    val tokens: TokenUsage,
    val latency: Duration,
    val isSucceeded: Boolean,
    val occurredAt: Instant,
)
