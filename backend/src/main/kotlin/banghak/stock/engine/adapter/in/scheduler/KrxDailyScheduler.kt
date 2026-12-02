package banghak.stock.engine.adapter.`in`.scheduler

import banghak.stock.core.usecase.CollectKrxDailyUseCase
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 한국거래소 일별 확정치 중 빠진 날이 있는지 한 시간마다 확인함.
 * 빠진 날이 없으면 DB 조회 한 번으로 끝남.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class KrxDailyScheduler(private val krx: CollectKrxDailyUseCase) {
    @Scheduled(
        initialDelayString = "\${stockholm.krx.initial-delay:PT3M}",
        fixedDelayString = "\${stockholm.krx.check-interval:PT1H}",
    )
    fun collectMissing() = krx.collectMissing()
}
