package banghak.stock.engine.adapter.`in`.web.notification

import banghak.stock.core.domain.account.Principal
import banghak.stock.core.domain.notification.Notification
import banghak.stock.core.domain.notification.NotificationInbox
import banghak.stock.core.domain.notification.NotificationLink
import banghak.stock.core.usecase.BrowseNotificationsUseCase
import banghak.stock.core.usecase.ReadNotificationsUseCase
import banghak.stock.engine.adapter.`in`.web.common.SymbolDto
import banghak.stock.shared.config.RuntimeProfiles
import com.fasterxml.jackson.annotation.JsonProperty
import java.time.Instant
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class NotificationLinkDto(val target: String, val symbol: SymbolDto?) {
    companion object {
        fun of(link: NotificationLink) =
            NotificationLinkDto(link.target.name, link.symbol?.let(SymbolDto::of))
    }
}

/**
 * 알림 한 건.
 * REST와 로컬 WebSocket이 같은 모양을 씀.
 */
data class NotificationDto(
    val id: String,
    val kind: String,
    val title: String,
    val body: String?,
    val link: NotificationLinkDto?,
    val createdAt: Instant,
    @get:JsonProperty("isRead") val isRead: Boolean,
) {
    companion object {
        fun of(notification: Notification) =
            NotificationDto(
                notification.id,
                notification.draft.kind.name,
                notification.draft.title,
                notification.draft.body,
                notification.draft.link?.let(NotificationLinkDto::of),
                notification.createdAt,
                notification.isRead,
            )
    }
}

data class NotificationInboxResponse(val items: List<NotificationDto>, val unreadCount: Int) {
    companion object {
        fun of(inbox: NotificationInbox) =
            NotificationInboxResponse(inbox.items.map(NotificationDto::of), inbox.unreadCount)
    }
}

data class ReadNotificationsRequest(val ids: List<String> = emptyList())

/**
 * 알림 센터(본인의 알림만).
 * 읽음 표시는 고른 것만 또는 전부이며, 다른 사용자의 알림 식별자를 보내도 바뀌지 않음.
 */
@RestController
@RequestMapping("/notifications")
@Profile(RuntimeProfiles.ENGINE)
class NotificationController(
    private val notifications: BrowseNotificationsUseCase,
    private val reader: ReadNotificationsUseCase,
) {
    @GetMapping
    fun inbox(
        principal: Principal,
        @RequestParam(defaultValue = "50") limit: Int,
    ): NotificationInboxResponse =
        NotificationInboxResponse.of(
            notifications.inbox(principal.userId, limit.coerceIn(1, MAX_LIMIT))
        )

    @PostMapping("/read")
    fun read(
        principal: Principal,
        @RequestBody request: ReadNotificationsRequest,
    ): NotificationInboxResponse {
        if (request.ids.isEmpty()) reader.markAllRead(principal.userId)
        else reader.markRead(principal.userId, request.ids)
        return NotificationInboxResponse.of(notifications.inbox(principal.userId, DEFAULT_LIMIT))
    }

    companion object {
        private const val DEFAULT_LIMIT = 50
        private const val MAX_LIMIT = 200
    }
}
