package banghak.stock.engine.application.notify

import banghak.stock.core.domain.account.NotificationChannel
import banghak.stock.core.domain.account.NotificationKind
import banghak.stock.core.domain.account.NotificationPreferences
import banghak.stock.core.domain.account.QuietHours
import banghak.stock.core.domain.identity.DeviceId
import banghak.stock.core.domain.identity.Ulid
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.notification.NotificationDraft
import banghak.stock.core.domain.notification.NotificationRoute
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.usecase.NotificationPreferencesUseCase
import banghak.stock.shared.crypto.UlidGenerator
import banghak.stock.support.MutableClock
import banghak.stock.support.fakes.MemoryNotificationStore
import banghak.stock.support.fakes.MemoryUserAccountPort
import banghak.stock.support.fakes.RecordingNotificationPush
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class NotificationCenterTest {
    // 한국 시간 2026-12-04 12:00
    private val clock = MutableClock(Instant.parse("2026-12-04T03:00:00Z"))
    private val walter = TradingFixtures.user
    private val jimin = UserId.from(Ulid.of(clock.instant(), ByteArray(10) { 7 }))
    private val store = MemoryNotificationStore()
    private val pusher = RecordingNotificationPush()
    private val users = MemoryUserAccountPort()
    private val saved = mutableMapOf<UserId, NotificationPreferences>()
    private val preferences =
        object : NotificationPreferencesUseCase {
            override fun notificationPreferences(userId: UserId) =
                saved[userId] ?: NotificationPreferences.DEFAULT

            override fun saveNotificationPreferences(
                userId: UserId,
                deviceId: DeviceId,
                preferences: NotificationPreferences,
            ) {
                saved[userId] = preferences
            }
        }
    private val center =
        NotificationCenter(store, pusher, preferences, users, UlidGenerator(clock), clock)

    @Test
    @DisplayName("알림을 알림 센터에 남기고 받는 사람의 화면에 밀며, 같은 일을 다시 알려도 한 번만 남고 한 번만 밂")
    fun recordsAndPushesOnce() {
        center.notify(draft(walter, "k1"))
        center.notify(draft(walter, "k1"))

        val inbox = center.inbox(walter, 10)
        assertThat(inbox.items.map { it.draft.dedupeKey }).containsExactly("k1")
        assertThat(inbox.unreadCount).isEqualTo(1)
        assertThat(inbox.items.single().id).startsWith("n_")
        assertThat(pusher.pushed.map { it.notification.draft.userId }).containsExactly(walter)
        assertThat(pusher.pushed.single().route)
            .isEqualTo(NotificationRoute(isRecorded = true, showsToast = true, showsSystem = true))
    }

    @Test
    @DisplayName("같은 키라도 받는 사람이 다르면 따로 남고, 남의 알림은 목록과 읽지 않은 수에 들지 않음")
    fun inboxIsPerUser() {
        center.notify(draft(walter, "k1"))
        center.notify(draft(jimin, "k1"))
        center.notify(draft(jimin, "k2"))

        assertThat(center.inbox(walter, 10).items).hasSize(1)
        assertThat(center.inbox(walter, 10).unreadCount).isEqualTo(1)
        assertThat(center.inbox(jimin, 10).items.map { it.draft.dedupeKey })
            .containsExactly("k2", "k1")
    }

    @Test
    @DisplayName("남의 알림 식별자로는 읽음 표시가 되지 않고, 모두 읽음도 본인의 알림에만 적용됨")
    fun readMarksOnlyOwnNotifications() {
        center.notify(draft(walter, "k1"))
        center.notify(draft(jimin, "k1"))
        val walters = center.inbox(walter, 10).items.single().id

        center.markRead(jimin, listOf(walters))
        assertThat(center.inbox(walter, 10).unreadCount).isEqualTo(1)

        center.markRead(walter, listOf(walters))
        assertThat(center.inbox(walter, 10).unreadCount).isZero()
        assertThat(center.inbox(walter, 10).items.single().readAt).isEqualTo(clock.instant())

        center.markAllRead(walter)
        assertThat(center.inbox(jimin, 10).unreadCount).isEqualTo(1)
    }

    @Test
    @DisplayName("방해 금지 시간에는 긴급이 아닌 알림을 남기기만 하고 띄우지 않음")
    fun quietHoursRecordWithoutAlert() {
        saved[walter] =
            NotificationPreferences.DEFAULT.copy(
                quietHours = QuietHours(true, LocalTime.of(11, 0), LocalTime.of(13, 0))
            )

        center.notify(draft(walter, "k1"))

        assertThat(center.inbox(walter, 10).items).hasSize(1)
        val route = pusher.pushed.single().route
        assertThat(route.showsToast).isFalse()
        assertThat(route.showsSystem).isFalse()
    }

    @Test
    @DisplayName("그 종류의 채널을 모두 끈 사람에게는 남기지도 밀지도 않고, 앱 안만 끈 사람에게는 남기지 않고 밀기만 함")
    fun respectsTurnedOffChannels() {
        saved[walter] = withChannels()
        saved[jimin] = withChannels(NotificationChannel.MACOS)

        center.notify(draft(walter, "k1"))
        center.notify(draft(jimin, "k1"))

        assertThat(store.saved).isEmpty()
        assertThat(pusher.pushed.map { it.notification.draft.userId }).containsExactly(jimin)
        assertThat(pusher.pushed.single().route.isRecorded).isFalse()
    }

    @Test
    @DisplayName("정확히 180일 된 알림은 남기고 그보다 오래된 알림만 지움")
    fun purgesOlderThanRetention() {
        users.save(TradingFixtures.account(walter))
        center.notify(draft(walter, "old"))
        clock.advance(Duration.ofSeconds(1))
        center.notify(draft(walter, "edge"))
        clock.advance(Duration.ofDays(180))

        center.purgeExpired()

        assertThat(center.inbox(walter, 10).items.map { it.draft.dedupeKey })
            .containsExactly("edge")
    }

    private fun withChannels(vararg channels: NotificationChannel) =
        NotificationPreferences.DEFAULT.copy(
            channels =
                NotificationPreferences.DEFAULT.channels +
                    (NotificationKind.DISCLOSURE to channels.toSet())
        )

    private fun draft(userId: UserId, key: String) =
        NotificationDraft(userId, NotificationKind.DISCLOSURE, key, "악재 공시 · 삼성전자")
}
