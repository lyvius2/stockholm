package banghak.stock.core.usecase

import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.notification.NotificationDraft
import banghak.stock.core.domain.notification.NotificationInbox
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.trading.FillIncrement

/** 알림 보내기. */
interface NotifyUseCase {
    /**
     * 받는 사람의 알림 설정대로 알림 센터에 남기고 열린 화면에 알림.
     * 같은 일의 알림이 이미 있거나 받는 사람이 그 종류를 모두 꺼 두었으면 아무 일도 하지 않음.
     */
    fun notify(draft: NotificationDraft)
}

/**
 * 일이 생겼음을 알릴 사람을 골라 알림.
 * 알림을 남기지 못해도 부른 쪽의 일(주문 기록·공시 기록)은 그대로 끝나야 하므로 예외를 올리지 않음.
 */
interface AnnounceUseCase {
    /**
     * 체결의 주인에게 알림.
     * 주문 기록이 확정된 뒤에 알림.
     */
    fun filled(fill: FillIncrement)

    /**
     * 그 종목을 보유했거나 관심종목에 넣은 사용자에게만 알림.
     * 비상장 법인의 공시는 알리지 않음.
     */
    fun disclosed(disclosure: KrDisclosure)

    /** 모든 사용자에게 알림. */
    fun pensionUpdated(dataset: PensionDataset)
}

/** 알림 센터 조회. */
interface BrowseNotificationsUseCase {
    /** 본인의 알림을 최근 것부터 돌려줌. */
    fun inbox(userId: UserId, limit: Int): NotificationInbox
}

/** 알림 읽음 표시. */
interface ReadNotificationsUseCase {
    /** 본인의 알림 중 [ids]에 든 것을 읽음으로 표시함. */
    fun markRead(userId: UserId, ids: Collection<String>)

    fun markAllRead(userId: UserId)
}

/** 보존 기간이 지난 알림 정리. */
interface PurgeNotificationsUseCase {
    /** 모든 사용자의 알림에서 보존 기간(180일)이 지난 것을 지움. */
    fun purgeExpired()
}
