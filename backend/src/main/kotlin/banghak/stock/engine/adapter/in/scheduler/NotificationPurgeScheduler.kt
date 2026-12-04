package banghak.stock.engine.adapter.`in`.scheduler

import banghak.stock.core.usecase.PurgeNotificationsUseCase
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** 보존 기간(180일)이 지난 알림을 하루 한 번 지움. */
@Component
@Profile(RuntimeProfiles.ENGINE)
class NotificationPurgeScheduler(private val notifications: PurgeNotificationsUseCase) {
    @Scheduled(initialDelayString = "PT10M", fixedDelayString = "P1D")
    fun purgeExpired() = notifications.purgeExpired()
}
