package banghak.stock.support.fakes

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.error.LlmProviderException
import banghak.stock.core.domain.llm.LlmCompletion
import banghak.stock.core.domain.llm.LlmModel
import banghak.stock.core.domain.llm.LlmRequest
import banghak.stock.core.domain.llm.LlmUsage
import banghak.stock.core.domain.llm.TokenUsage
import banghak.stock.core.port.LlmPort
import banghak.stock.core.port.LlmUsagePort
import banghak.stock.support.MutableClock
import java.time.Duration

/**
 * 정해 둔 답을 돌려주는 제공자.
 * 부를 때마다 [latency]만큼 시계를 돌리고, [isFailing]이면 답하지 못함.
 */
class ScriptedLlmProvider(
    override val provider: CredentialKind,
    private val clock: MutableClock,
    private val latency: Duration = Duration.ofSeconds(2),
) : LlmPort {
    var isFailing = false
    val received = mutableListOf<LlmRequest>()

    override fun complete(model: LlmModel, request: LlmRequest): LlmCompletion {
        received += request
        clock.advance(latency)
        if (isFailing) throw LlmProviderException("$provider 시간 초과")
        return LlmCompletion("${model.name}의 답", TokenUsage(input = 120, output = 30))
    }
}

/** 원장에 적은 사용 기록을 기억함. */
class RecordingLlmUsage : LlmUsagePort {
    val recorded = mutableListOf<LlmUsage>()

    override fun record(usage: LlmUsage) {
        recorded += usage
    }
}
