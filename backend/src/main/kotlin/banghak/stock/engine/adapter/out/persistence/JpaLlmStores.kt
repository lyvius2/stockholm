package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.llm.LlmModel
import banghak.stock.core.domain.llm.LlmPurpose
import banghak.stock.core.domain.llm.LlmUsage
import banghak.stock.core.port.LlmRoutePort
import banghak.stock.core.port.LlmUsagePort
import banghak.stock.engine.adapter.out.persistence.entity.LlmRouteKey
import banghak.stock.engine.adapter.out.persistence.entity.LlmUsageEntity
import banghak.stock.engine.adapter.out.persistence.repository.LlmRouteRepository
import banghak.stock.engine.adapter.out.persistence.repository.LlmUsageRepository
import banghak.stock.shared.config.RuntimeProfiles
import banghak.stock.shared.crypto.UlidGenerator
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper

/**
 * 설치 공통 경로를 읽음.
 * 페르소나 전용 경로가 있으면 그것을, 없으면 목적의 공통 경로를 돌려줌.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class JpaLlmRouteStore(private val repository: LlmRouteRepository) : LlmRoutePort {
    private val json = JsonMapper.builder().build()

    @Transactional(readOnly = true)
    override fun chain(purpose: LlmPurpose, personaId: String?): List<LlmModel> {
        val own = personaId?.let { find(purpose, it) }
        return decode((own ?: find(purpose, COMMON))?.chainJson)
    }

    private fun find(purpose: LlmPurpose, personaId: String) =
        repository.findById(LlmRouteKey(INSTALL_SCOPE, purpose.name, personaId)).orElse(null)

    // 이 버전이 모르는 제공자 이름이 든 칸은 버림(뒤 버전이 제공자를 더한 뒤 앞 버전으로 되돌아온 경우)
    private fun decode(chainJson: String?): List<LlmModel> {
        if (chainJson == null) return emptyList()
        return json.readValue(chainJson, Array<StoredStep>::class.java).mapNotNull { step ->
            CredentialKind.entries
                .firstOrNull { it.name == step.provider && it.isLlm }
                ?.let { LlmModel(it, step.model) }
        }
    }

    private data class StoredStep(val provider: String = "", val model: String = "")

    companion object {
        const val INSTALL_SCOPE = "INSTALL"
        const val COMMON = ""
    }
}

/** LLM 사용 원장에 한 줄씩 더함. */
@Component
@Profile(RuntimeProfiles.ENGINE)
class JpaLlmUsageLedger(
    private val repository: LlmUsageRepository,
    private val ulids: UlidGenerator,
) : LlmUsagePort {
    @Transactional
    override fun record(usage: LlmUsage) {
        repository.save(
            LlmUsageEntity(
                usageId = ID_PREFIX + ulids.next().value,
                userId = usage.userId.value,
                purpose = usage.purpose.name,
                personaId = usage.personaId,
                provider = usage.model.provider.name,
                model = usage.model.name,
                inputTokens = usage.tokens.input,
                outputTokens = usage.tokens.output,
                cachedTokens = usage.tokens.cached,
                latencyMillis = usage.latency.toMillis(),
                success = usage.isSucceeded,
                sensitivity = usage.sensitivity.name,
                occurredAt = usage.occurredAt,
            )
        )
    }

    companion object {
        private const val ID_PREFIX = "lu_"
    }
}
