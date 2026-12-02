package banghak.stock.engine.adapter.`in`.scheduler

import banghak.stock.core.usecase.SyncCorpDirectoryUseCase
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 법인 고유번호 대응이 오래됐는지 한 시간마다 확인함.
 * 확인은 DB 조회 한 번이라 가볍고, 받지 못했을 때는 다음 확인에서 다시 시도함.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class CorpDirectoryScheduler(private val directory: SyncCorpDirectoryUseCase) {
    @Scheduled(
        initialDelayString = "\${stockholm.corp-directory.initial-delay:PT2M}",
        fixedDelayString = "\${stockholm.corp-directory.check-interval:PT1H}",
    )
    fun syncIfStale() = directory.syncIfStale()
}
