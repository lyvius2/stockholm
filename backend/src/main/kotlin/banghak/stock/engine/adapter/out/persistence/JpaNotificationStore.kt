package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.account.NotificationKind
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.notification.Notification
import banghak.stock.core.domain.notification.NotificationDraft
import banghak.stock.core.domain.notification.NotificationLink
import banghak.stock.core.domain.notification.NotificationTarget
import banghak.stock.core.port.NotificationStorePort
import banghak.stock.engine.adapter.out.persistence.entity.NotificationEntity
import banghak.stock.engine.adapter.out.persistence.repository.NotificationRepository
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Instant
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper

/**
 * 알림을 notification 표에 남김.
 * 같은 사용자·종류·중복 방지 키는 표의 유일 인덱스가 막지만, 예외로 트랜잭션을 깨지 않게 먼저 있는지 확인함.
 * 알림을 만드는 쪽은 스케줄러와 주문 스트림이라 같은 알림을 동시에 두 번 넣는 일은 없음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class JpaNotificationStore(private val notifications: NotificationRepository) :
    NotificationStorePort {
    private val json = JsonMapper.builder().build()

    @Transactional
    override fun saveIfNew(notification: Notification): Boolean {
        val draft = notification.draft
        if (notifications.countSame(draft.userId.value, draft.kind.name, draft.dedupeKey) > 0)
            return false
        notifications.save(toEntity(notification))
        return true
    }

    @Transactional(readOnly = true)
    override fun recent(userId: UserId, limit: Int): List<Notification> =
        notifications.findRecent(userId.value, Limit.of(limit)).map(::toDomain)

    @Transactional(readOnly = true)
    override fun unreadCount(userId: UserId): Int = notifications.countUnread(userId.value).toInt()

    @Transactional
    override fun markRead(userId: UserId, ids: Collection<String>, at: Instant) {
        // SQLite의 바인드 변수 한도를 넘지 않게 나눠 고침
        ids.chunked(IN_CHUNK).forEach { notifications.markRead(userId.value, it, at) }
    }

    @Transactional
    override fun markAllRead(userId: UserId, at: Instant) {
        notifications.markAllRead(userId.value, at)
    }

    @Transactional
    override fun deleteOlderThan(userId: UserId, before: Instant) {
        notifications.deleteOld(userId.value, before)
    }

    private fun toEntity(notification: Notification) =
        NotificationEntity(
            notificationId = notification.id,
            userId = notification.draft.userId.value,
            kind = notification.draft.kind.name,
            dedupeKey = notification.draft.dedupeKey,
            title = notification.draft.title,
            body = notification.draft.body,
            linkJson = notification.draft.link?.let(::encode),
            createdAt = notification.createdAt,
            readAt = notification.readAt,
        )

    private fun toDomain(row: NotificationEntity) =
        Notification(
            id = row.notificationId,
            draft =
                NotificationDraft(
                    userId = UserId(row.userId),
                    kind = NotificationKind.valueOf(row.kind),
                    dedupeKey = row.dedupeKey,
                    title = row.title,
                    body = row.body,
                    link = row.linkJson?.let(::decode),
                ),
            createdAt = row.createdAt,
            readAt = row.readAt,
        )

    private fun encode(link: NotificationLink): String =
        json.writeValueAsString(
            StoredLink(link.target.name, link.symbol?.market?.name, link.symbol?.code)
        )

    private fun decode(text: String): NotificationLink {
        val stored = json.readValue(text, StoredLink::class.java)
        val market = stored.market
        val code = stored.code
        return NotificationLink(
            NotificationTarget.valueOf(stored.target),
            if (market != null && code != null) Symbol(Market.valueOf(market), code) else null,
        )
    }

    private data class StoredLink(
        val target: String = "",
        val market: String? = null,
        val code: String? = null,
    )

    companion object {
        private const val IN_CHUNK = 500
    }
}
