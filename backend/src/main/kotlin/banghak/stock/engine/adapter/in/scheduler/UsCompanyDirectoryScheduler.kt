package banghak.stock.engine.adapter.`in`.scheduler

import banghak.stock.core.usecase.SyncUsCompanyDirectoryUseCase
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 미국 티커와 CIK 대응이 오래됐는지 한 시간마다 확인함.
 * 확인은 DB 조회 한 번임.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class UsCompanyDirectoryScheduler(private val directory: SyncUsCompanyDirectoryUseCase) {
    @Scheduled(
        initialDelayString = "\${stockholm.us-directory.initial-delay:PT150S}",
        fixedDelayString = "\${stockholm.us-directory.check-interval:PT1H}",
    )
    fun syncIfStale() = directory.syncIfStale()
}
