package banghak.stock.engine.adapter.out.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.io.Serializable
import java.time.Instant

@Embeddable
data class LlmRouteKey(
    @Column(name = "scope") val scope: String,
    @Column(name = "purpose") val purpose: String,
    @Column(name = "persona_id") val personaId: String,
) : Serializable

/** 목적(과 페르소나)마다 시도할 제공자·모델의 순서. */
@Entity
@Table(name = "llm_route")
class LlmRouteEntity(
    @EmbeddedId val key: LlmRouteKey,
    @Column(name = "chain_json", nullable = false) var chainJson: String,
    @Column(name = "updated_at", nullable = false) var updatedAt: Instant,
    @Column(name = "updated_by") var updatedBy: String? = null,
)

/** 제공자를 실제로 부른 기록 한 줄. */
@Entity
@Table(name = "llm_usage")
class LlmUsageEntity(
    @Id @Column(name = "usage_id") val usageId: String,
    @Column(name = "user_id", nullable = false) val userId: String,
    @Column(nullable = false) val purpose: String,
    @Column(name = "persona_id") val personaId: String?,
    @Column(nullable = false) val provider: String,
    @Column(nullable = false) val model: String,
    @Column(name = "input_tokens", nullable = false) val inputTokens: Int,
    @Column(name = "output_tokens", nullable = false) val outputTokens: Int,
    @Column(name = "cached_tokens", nullable = false) val cachedTokens: Int,
    @Column(name = "latency_ms", nullable = false) val latencyMillis: Long,
    @Column(nullable = false) val success: Boolean,
    @Column(nullable = false) val sensitivity: String,
    @Column(name = "occurred_at", nullable = false) val occurredAt: Instant,
)
