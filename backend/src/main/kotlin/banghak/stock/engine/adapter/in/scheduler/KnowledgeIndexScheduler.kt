package banghak.stock.engine.adapter.`in`.scheduler

import banghak.stock.core.usecase.MaintainKnowledgeIndexUseCase
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 색인 대기 중인 지식 문서를 주기적으로 색인함.
 * 대기 문서가 없으면 DB 조회 한 번으로 끝남.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class KnowledgeIndexScheduler(private val maintenance: MaintainKnowledgeIndexUseCase) {
    @Scheduled(
        initialDelayString = "\${stockholm.knowledge.index-initial-delay:PT45S}",
        fixedDelayString = "\${stockholm.knowledge.index-interval:PT15S}",
    )
    fun indexPending() = maintenance.indexPending()
}
