package banghak.stock.engine.adapter.`in`.scheduler

import banghak.stock.core.usecase.CollectDisclosureBodiesUseCase
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 원문을 받을 공시가 있으면 한 묶음씩 받음.
 * 받을 것이 없으면 DB 조회 한 번으로 끝남.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class DisclosureBodyScheduler(private val bodies: CollectDisclosureBodiesUseCase) {
    @Scheduled(
        initialDelayString = "\${stockholm.disclosure-body.initial-delay:PT2M}",
        fixedDelayString = "\${stockholm.disclosure-body.check-interval:PT1M}",
    )
    fun collect() = bodies.collect()
}
