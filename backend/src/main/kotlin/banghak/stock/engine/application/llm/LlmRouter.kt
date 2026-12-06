package banghak.stock.engine.application.llm

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.CredentialStatus
import banghak.stock.core.domain.error.LlmProviderException
import banghak.stock.core.domain.error.LlmUnavailableException
import banghak.stock.core.domain.llm.LlmCompletion
import banghak.stock.core.domain.llm.LlmModel
import banghak.stock.core.domain.llm.LlmRequest
import banghak.stock.core.domain.llm.LlmResponse
import banghak.stock.core.domain.llm.LlmUsage
import banghak.stock.core.domain.llm.RouteAttempt
import banghak.stock.core.domain.llm.RouteOutcome
import banghak.stock.core.domain.llm.Sensitivity
import banghak.stock.core.domain.llm.TokenUsage
import banghak.stock.core.port.CredentialMetaPort
import banghak.stock.core.port.LlmPort
import banghak.stock.core.port.LlmRoutePort
import banghak.stock.core.port.LlmUsagePort
import banghak.stock.core.port.PersonalDataConsentPort
import banghak.stock.core.usecase.CompleteLlmUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Semaphore
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service

/**
 * 목적의 경로를 앞에서부터 시도해 처음 얻은 답을 돌려줌.
 * 키가 검증되지 않은 제공자와, 개인 자료가 든 요청을 보내도록 허용받지 못한 제공자는 부르지 않고 건너뜀.
 * 허용된 제공자가 모두 실패해도 허용되지 않은 제공자로는 넘어가지 않음.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class LlmRouter(
    providers: List<LlmPort>,
    private val gates: LlmGates,
    private val ledger: LlmUsagePort,
    private val llmCallSemaphore: Semaphore,
    private val clock: Clock,
) : CompleteLlmUseCase {
    private val log = LoggerFactory.getLogger(javaClass)
    private val providers: Map<CredentialKind, LlmPort> = providers.associateBy { it.provider }

    override fun complete(request: LlmRequest): LlmResponse {
        val ready = readyProviders()
        val trace = mutableListOf<RouteAttempt>()
        for (model in gates.routes.chain(request.purpose, request.personaId)) {
            val skipped = skipReason(model, request, ready)
            val answer = if (skipped == null) call(model, request) else null
            trace += RouteAttempt(model, skipped ?: outcomeOf(answer))
            if (answer != null) return answer.toResponse(model, trace)
        }
        log.warn("LLM 경로가 모두 답하지 못했다. 목적={}, 거친 칸={}", request.purpose, trace.size)
        throw LlmUnavailableException("AI 응답을 받지 못했습니다. 잠시 뒤 다시 시도해 주세요")
    }

    private fun readyProviders(): Set<CredentialKind> =
        gates.credentials
            .findShared()
            .filter { it.status == CredentialStatus.VERIFIED && it.kind in providers }
            .map { it.kind }
            .toSet()

    private fun skipReason(
        model: LlmModel,
        request: LlmRequest,
        ready: Set<CredentialKind>,
    ): RouteOutcome? =
        when {
            isPersonalDataBlocked(model, request) -> RouteOutcome.PERSONAL_DATA_BLOCKED
            model.provider !in ready -> RouteOutcome.PROVIDER_NOT_READY
            else -> null
        }

    private fun isPersonalDataBlocked(model: LlmModel, request: LlmRequest): Boolean =
        request.sensitivity == Sensitivity.PERSONAL &&
            !gates.consent.allows(request.userId, model.provider)

    private fun outcomeOf(answer: Answer?): RouteOutcome =
        if (answer == null) RouteOutcome.FAILED else RouteOutcome.SUCCEEDED

    /** 실패하면 원장에 실패로 적고 null을 돌려주어 다음 칸으로 넘어가게 함. */
    private fun call(model: LlmModel, request: LlmRequest): Answer? {
        llmCallSemaphore.acquire()
        val startedAt = clock.instant()
        try {
            val completion = providers.getValue(model.provider).complete(model, request)
            val used = usage(Call(model, request, startedAt), completion)
            ledger.record(used)
            return Answer(completion, used.latency)
        } catch (failure: LlmProviderException) {
            log.warn("LLM 제공자가 답하지 못해 다음 경로로 넘어간다. 목적={}, 사유={}", request.purpose, failure.message)
            ledger.record(usage(Call(model, request, startedAt), null))
            return null
        } finally {
            llmCallSemaphore.release()
        }
    }

    private fun usage(call: Call, completion: LlmCompletion?): LlmUsage {
        val now = clock.instant()
        return LlmUsage(
            userId = call.request.userId,
            purpose = call.request.purpose,
            personaId = call.request.personaId,
            sensitivity = call.request.sensitivity,
            model = call.model,
            tokens = completion?.usage ?: TokenUsage.NONE,
            latency = Duration.between(call.startedAt, now),
            isSucceeded = completion != null,
            occurredAt = now,
        )
    }

    private data class Call(val model: LlmModel, val request: LlmRequest, val startedAt: Instant)

    private data class Answer(val completion: LlmCompletion, val latency: Duration) {
        fun toResponse(model: LlmModel, trace: List<RouteAttempt>) =
            LlmResponse(completion.text, model, completion.usage, latency, trace.toList())
    }
}

/** 경로와, 그 경로의 칸을 부를 수 있는지 정하는 두 조건. */
@Component
@Profile(RuntimeProfiles.ENGINE)
class LlmGates(
    val routes: LlmRoutePort,
    val credentials: CredentialMetaPort,
    val consent: PersonalDataConsentPort,
)
