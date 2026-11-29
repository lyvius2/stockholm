package banghak.stock.engine.adapter.`in`.scheduler

import banghak.stock.core.usecase.RefreshIndexTickerUseCase
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 지수 티커를 5분마다 새로 받음(설정으로 늘릴 수만 있음). */
@Component
@Profile(RuntimeProfiles.ENGINE)
class IndexTickerScheduler(private val ticker: RefreshIndexTickerUseCase) {
    @Scheduled(
        initialDelayString = "\${stockholm.index-ticker.initial-delay:PT45S}",
        fixedDelayString = "\${stockholm.index-ticker.interval:PT5M}",
    )
    fun refresh() = ticker.refresh()

    // 값이 하나도 없는 동안(설치·키 등록 직후)에는 5분을 기다리지 않고 30초마다 다시 받음
    @Scheduled(
        initialDelayString = "\${stockholm.index-ticker.fill-interval:PT30S}",
        fixedDelayString = "\${stockholm.index-ticker.fill-interval:PT30S}",
    )
    fun fillWhenEmpty() = ticker.refreshIfEmpty()
}
