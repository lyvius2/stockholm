package banghak.stock.engine.adapter.`in`.scheduler

import banghak.stock.core.usecase.CheckPensionHoldingsUseCase
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 국민연금 보유 자료를 확인할 때가 됐는지 한 시간마다 봄.
 * 때가 아니면 아무것도 부르지 않음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class PensionHoldingsScheduler(private val pension: CheckPensionHoldingsUseCase) {
    @Scheduled(
        initialDelayString = "\${stockholm.pension.initial-delay:PT4M}",
        fixedDelayString = "\${stockholm.pension.check-interval:PT1H}",
    )
    fun checkIfStale() = pension.checkIfStale()
}
