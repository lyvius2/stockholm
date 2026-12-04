package banghak.stock.core.domain.notification

import banghak.stock.core.domain.account.NotificationChannel
import banghak.stock.core.domain.account.NotificationKind
import banghak.stock.core.domain.account.NotificationPreferences
import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.market.Symbol
import java.time.Instant
import java.time.LocalTime

/** 알림을 눌렀을 때 화면이 여는 곳. */
enum class NotificationTarget {
    /** 그 종목으로 바꾸고 종목 정보 서랍의 공시 탭을 엶. */
    STOCK_DISCLOSURES,

    /** 연기금종목 모달을 엶. */
    PENSION_HOLDINGS,

    /** 그 종목으로 바꿈(3번 영역의 주문 표가 보임). */
    STOCK_ORDERS,
}

/**
 * 알림이 가리키는 곳.
 * 종목이 필요한 곳([NotificationTarget.STOCK_DISCLOSURES]·[NotificationTarget.STOCK_ORDERS])은 종목이 있어야 함.
 */
data class NotificationLink(val target: NotificationTarget, val symbol: Symbol? = null) {
    init {
        if (target != NotificationTarget.PENSION_HOLDINGS && symbol == null)
            throw InvalidValueException("이 알림이 가리키는 종목이 없습니다: $target")
    }
}

/**
 * 한 사용자에게 보낼 알림의 내용.
 * 같은 사용자·종류·[dedupeKey]의 알림은 한 번만 남으므로, 같은 일을 다시 감지해도 두 번 알리지 않음.
 */
data class NotificationDraft(
    val userId: UserId,
    val kind: NotificationKind,
    val dedupeKey: String,
    val title: String,
    val body: String? = null,
    val link: NotificationLink? = null,
) {
    init {
        if (dedupeKey.isBlank()) throw InvalidValueException("알림의 중복 방지 키가 비어 있습니다")
        if (title.isBlank()) throw InvalidValueException("알림 제목이 비어 있습니다")
    }
}

/** 알림 센터에 남은 알림. */
data class Notification(
    val id: String,
    val draft: NotificationDraft,
    val createdAt: Instant,
    val readAt: Instant? = null,
) {
    val isRead: Boolean
        get() = readAt != null
}

/** 한 사용자의 알림 목록과 읽지 않은 수. */
data class NotificationInbox(val items: List<Notification>, val unreadCount: Int)

/**
 * 알림 하나를 어디로 보낼지.
 * 사용자의 알림 설정과 방해 금지 시간으로 정함.
 *
 * @param isRecorded 알림 센터에 남김(앱 안 채널이 켜져 있음)
 * @param showsToast 화면에 토스트를 띄움
 * @param showsSystem 창이 닫혀 있을 때 macOS 알림을 띄움
 */
data class NotificationRoute(
    val isRecorded: Boolean,
    val showsToast: Boolean,
    val showsSystem: Boolean,
) {
    val isSilent: Boolean
        get() = !isRecorded && !showsSystem

    companion object {
        /**
         * 방해 금지 시간에는 긴급으로 표시한 종류만 토스트와 macOS 알림을 띄움.
         * 그 밖의 종류도 알림 센터에는 남아 나중에 볼 수 있음.
         *
         * @param localTime 한국 시간의 지금 시각
         */
        fun of(
            preferences: NotificationPreferences,
            kind: NotificationKind,
            localTime: LocalTime,
        ): NotificationRoute {
            val channels = preferences.channelsOf(kind)
            val isQuiet = preferences.quietHours.covers(localTime) && !preferences.isUrgent(kind)
            val isInApp = NotificationChannel.APP in channels
            return NotificationRoute(
                isRecorded = isInApp,
                showsToast = isInApp && !isQuiet,
                showsSystem = NotificationChannel.MACOS in channels && !isQuiet,
            )
        }
    }
}

/** 받는 화면에 밀어 보내는 알림과 보이는 방법. */
data class NotificationDelivery(val notification: Notification, val route: NotificationRoute)

/**
 * 알림 보존 기간.
 * 이보다 오래된 알림은 지움.
 */
object NotificationRetention {
    const val DAYS = 180L
}
