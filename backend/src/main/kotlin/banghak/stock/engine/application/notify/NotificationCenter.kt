package banghak.stock.engine.application.notify

import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.notification.Notification
import banghak.stock.core.domain.notification.NotificationDelivery
import banghak.stock.core.domain.notification.NotificationDraft
import banghak.stock.core.domain.notification.NotificationInbox
import banghak.stock.core.domain.notification.NotificationRetention
import banghak.stock.core.domain.notification.NotificationRoute
import banghak.stock.core.port.NotificationPushPort
import banghak.stock.core.port.NotificationStorePort
import banghak.stock.core.port.UserAccountPort
import banghak.stock.core.usecase.BrowseNotificationsUseCase
import banghak.stock.core.usecase.NotificationPreferencesUseCase
import banghak.stock.core.usecase.NotifyUseCase
import banghak.stock.core.usecase.PurgeNotificationsUseCase
import banghak.stock.core.usecase.ReadNotificationsUseCase
import banghak.stock.shared.config.RuntimeProfiles
import banghak.stock.shared.crypto.UlidGenerator
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 알림 센터.
 * 알림을 만드는 쪽(체결·공시·자료 갱신)은 내용만 넘기고, 남길지·띄울지는 받는 사람의 알림 설정으로 여기서 정함.
 * Slack 발송은 아직 없음.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class NotificationCenter(
    private val store: NotificationStorePort,
    private val pusher: NotificationPushPort,
    private val preferences: NotificationPreferencesUseCase,
    private val users: UserAccountPort,
    private val ulids: UlidGenerator,
    private val clock: Clock,
) : NotifyUseCase, BrowseNotificationsUseCase, ReadNotificationsUseCase, PurgeNotificationsUseCase {
    override fun notify(draft: NotificationDraft) {
        val now = clock.instant()
        val route =
            NotificationRoute.of(
                preferences.notificationPreferences(draft.userId),
                draft.kind,
                now.atZone(SEOUL).toLocalTime(),
            )
        if (route.isSilent) return
        val notification = Notification(newId(), draft, now)
        // 알림 센터에 남기지 않는 설정이면 중복을 가릴 기록이 없으므로 그때그때 띄우기만 함
        if (route.isRecorded && !store.saveIfNew(notification)) return
        pusher.push(NotificationDelivery(notification, route))
    }

    override fun inbox(userId: UserId, limit: Int): NotificationInbox =
        NotificationInbox(store.recent(userId, limit), store.unreadCount(userId))

    override fun markRead(userId: UserId, ids: Collection<String>) {
        if (ids.isNotEmpty()) store.markRead(userId, ids, clock.instant())
    }

    override fun markAllRead(userId: UserId) = store.markAllRead(userId, clock.instant())

    override fun purgeExpired() {
        val before = clock.instant().minus(Duration.ofDays(NotificationRetention.DAYS))
        users.findAll().forEach { store.deleteOlderThan(it.userId, before) }
    }

    private fun newId(): String = ID_PREFIX + ulids.next().value

    companion object {
        private const val ID_PREFIX = "n_"
        private val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
    }
}
