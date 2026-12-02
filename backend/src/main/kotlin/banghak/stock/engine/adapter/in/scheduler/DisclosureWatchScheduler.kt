package banghak.stock.engine.adapter.`in`.scheduler

import banghak.stock.core.usecase.WatchDisclosuresUseCase
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 새 공시를 주기적으로 살핌.
 * 새 공시가 없으면 DART 호출 한 번으로 끝나므로 하루 20,000건 한도에 한참 못 미침.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class DisclosureWatchScheduler(private val disclosures: WatchDisclosuresUseCase) {
    @Scheduled(
        initialDelayString = "\${stockholm.disclosures.initial-delay:PT90S}",
        fixedDelayString = "\${stockholm.disclosures.interval:PT10M}",
    )
    fun watch() = disclosures.watch()
}
