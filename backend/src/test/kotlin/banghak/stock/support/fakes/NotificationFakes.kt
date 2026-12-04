package banghak.stock.support.fakes

import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.notification.Notification
import banghak.stock.core.domain.notification.NotificationDelivery
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.trading.FillIncrement
import banghak.stock.core.port.NotificationPushPort
import banghak.stock.core.port.NotificationStorePort
import banghak.stock.core.usecase.AnnounceUseCase
import java.time.Instant

/** 무엇을 알리라고 했는지만 기억하는 알림원. */
class RecordingAnnouncer : AnnounceUseCase {
    val fills = mutableListOf<FillIncrement>()
    val disclosures = mutableListOf<KrDisclosure>()
    val pensionDatasets = mutableListOf<PensionDataset>()

    override fun filled(fill: FillIncrement) {
        fills += fill
    }

    override fun disclosed(disclosure: KrDisclosure) {
        disclosures += disclosure
    }

    override fun pensionUpdated(dataset: PensionDataset) {
        pensionDatasets += dataset
    }
}

/**
 * 알림 저장소의 메모리 구현.
 * 넣은 순서를 기억하고 최근 것부터 돌려줌.
 */
class MemoryNotificationStore : NotificationStorePort {
    val saved = mutableListOf<Notification>()

    override fun saveIfNew(notification: Notification): Boolean {
        val draft = notification.draft
        val isKnown = saved.any {
            it.draft.userId == draft.userId &&
                it.draft.kind == draft.kind &&
                it.draft.dedupeKey == draft.dedupeKey
        }
        if (!isKnown) saved += notification
        return !isKnown
    }

    override fun recent(userId: UserId, limit: Int): List<Notification> =
        saved.filter { it.draft.userId == userId }.reversed().take(limit)

    override fun unreadCount(userId: UserId): Int = saved.count {
        it.draft.userId == userId && !it.isRead
    }

    override fun markRead(userId: UserId, ids: Collection<String>, at: Instant) = update {
        if (it.draft.userId == userId && it.id in ids && !it.isRead) at else it.readAt
    }

    override fun markAllRead(userId: UserId, at: Instant) = update {
        if (it.draft.userId == userId && !it.isRead) at else it.readAt
    }

    override fun deleteOlderThan(userId: UserId, before: Instant) {
        saved.removeAll { it.draft.userId == userId && it.createdAt < before }
    }

    private fun update(readAtOf: (Notification) -> Instant?) {
        saved.replaceAll { it.copy(readAt = readAtOf(it)) }
    }
}

/** 화면으로 밀어 보낸 알림을 기억함. */
class RecordingNotificationPush : NotificationPushPort {
    val pushed = mutableListOf<NotificationDelivery>()

    override fun push(delivery: NotificationDelivery) {
        pushed += delivery
    }
}
