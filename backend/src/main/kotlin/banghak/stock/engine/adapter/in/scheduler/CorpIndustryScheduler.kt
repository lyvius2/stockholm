package banghak.stock.engine.adapter.`in`.scheduler

import banghak.stock.core.usecase.SyncCorpIndustryUseCase
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 업종 코드를 아직 받지 않은 법인이 있으면 한 묶음씩 받음.
 * 다 받은 뒤에는 DB 조회 한 번으로 끝나므로 가볍고, 새로 상장한 법인은 다음 확인에서 채워짐.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class CorpIndustryScheduler(private val industries: SyncCorpIndustryUseCase) {
    @Scheduled(
        initialDelayString = "\${stockholm.corp-industry.initial-delay:PT3M}",
        fixedDelayString = "\${stockholm.corp-industry.check-interval:PT1M}",
    )
    fun syncMissing() = industries.syncMissing()
}
