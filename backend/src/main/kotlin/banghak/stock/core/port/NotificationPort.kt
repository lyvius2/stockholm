package banghak.stock.core.port

import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.notification.Notification
import banghak.stock.core.domain.notification.NotificationDelivery
import java.time.Instant

/**
 * 알림 센터의 저장소.
 * 모든 조회·변경은 한 사용자의 알림 안에서만 일어남.
 */
interface NotificationStorePort {
    /**
     * 알림을 남김.
     *
     * @return 새로 남겼으면 true. 같은 사용자·종류·중복 방지 키의 알림이 이미 있으면 남기지 않고 false
     */
    fun saveIfNew(notification: Notification): Boolean

    /** 사용자의 알림을 최근 것부터 [limit]건까지. */
    fun recent(userId: UserId, limit: Int): List<Notification>

    fun unreadCount(userId: UserId): Int

    /**
     * 사용자의 알림 중 [ids]에 든 것을 읽음으로 표시함.
     * 다른 사용자의 알림은 바뀌지 않음.
     */
    fun markRead(userId: UserId, ids: Collection<String>, at: Instant)

    fun markAllRead(userId: UserId, at: Instant)

    /** 사용자의 알림 중 [before]보다 먼저 만든 것을 지움. */
    fun deleteOlderThan(userId: UserId, before: Instant)
}

/** 열려 있는 화면으로 알림을 밀어 보내는 길. */
interface NotificationPushPort {
    /**
     * [NotificationDelivery]의 주인이 연 화면에만 보냄.
     * 열린 화면이 없으면 아무 일도 하지 않음.
     */
    fun push(delivery: NotificationDelivery)
}
