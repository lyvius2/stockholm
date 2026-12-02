package banghak.stock.engine.adapter.`in`.scheduler

import banghak.stock.core.usecase.CollectNewsUseCase
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 뉴스 피드를 주기적으로 받음.
 * 피드가 설정돼 있지 않으면 아무것도 하지 않음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class NewsCollectionScheduler(private val news: CollectNewsUseCase) {
    @Scheduled(
        initialDelayString = "\${stockholm.news.initial-delay:PT1M}",
        fixedDelayString = "\${stockholm.news.interval:PT10M}",
    )
    fun collect() = news.collect()
}
