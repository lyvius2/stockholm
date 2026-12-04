package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.account.NotificationKind
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.notification.Notification
import banghak.stock.core.domain.notification.NotificationDraft
import banghak.stock.core.domain.notification.NotificationInbox
import banghak.stock.core.domain.notification.NotificationLink
import banghak.stock.core.domain.notification.NotificationTarget
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.usecase.BrowseNotificationsUseCase
import banghak.stock.core.usecase.ReadNotificationsUseCase
import banghak.stock.engine.adapter.`in`.web.notification.NotificationController
import banghak.stock.support.web.ApiTestSupport
import banghak.stock.support.web.ApiTestSupport.assertConforms
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class NotificationApiTest {
    private val user = TradingFixtures.user
    private val asked = mutableListOf<Pair<UserId, Int>>()
    private val readRequests = mutableListOf<Pair<UserId, Collection<String>>>()
    private val allReadBy = mutableListOf<UserId>()
    private val notifications =
        object : BrowseNotificationsUseCase {
            override fun inbox(userId: UserId, limit: Int): NotificationInbox {
                asked += userId to limit
                return NotificationInbox(
                    listOf(
                        Notification(
                            "n_2",
                            NotificationDraft(
                                userId,
                                NotificationKind.DISCLOSURE,
                                "20261204000001",
                                "악재 공시 · 삼성전자",
                                "유상증자결정",
                                NotificationLink(
                                    NotificationTarget.STOCK_DISCLOSURES,
                                    TradingFixtures.samsung,
                                ),
                            ),
                            TradingFixtures.now,
                        ),
                        Notification(
                            "n_1",
                            NotificationDraft(
                                userId,
                                NotificationKind.DATA_UPDATE,
                                "pension:1",
                                "국민연금 보유 자료가 새로 나왔습니다",
                                link = NotificationLink(NotificationTarget.PENSION_HOLDINGS),
                            ),
                            TradingFixtures.now,
                            readAt = TradingFixtures.now,
                        ),
                    ),
                    1,
                )
            }
        }
    private val reader =
        object : ReadNotificationsUseCase {
            override fun markRead(userId: UserId, ids: Collection<String>) {
                readRequests += userId to ids
            }

            override fun markAllRead(userId: UserId) {
                allReadBy += userId
            }
        }
    private val mvc = ApiTestSupport.mockMvc(NotificationController(notifications, reader))

    @Test
    @DisplayName("알림 목록은 세션 사용자의 것만 묻고, 가리키는 곳과 읽음 여부·읽지 않은 수를 스키마대로 돌려줌")
    fun inbox() {
        val body =
            mvc.perform(get("/notifications"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.unreadCount").value(1))
                .andExpect(jsonPath("$.items[0].kind").value("DISCLOSURE"))
                .andExpect(jsonPath("$.items[0].link.target").value("STOCK_DISCLOSURES"))
                .andExpect(jsonPath("$.items[0].link.symbol.code").value("005930"))
                .andExpect(jsonPath("$.items[0].isRead").value(false))
                .andExpect(jsonPath("$.items[1].link.symbol").isEmpty)
                .andExpect(jsonPath("$.items[1].body").isEmpty)
                .andExpect(jsonPath("$.items[1].isRead").value(true))
                .andReturn()
                .response
                .contentAsString

        assertConforms(body, "api-notifications")
        assertThat(asked).containsExactly(user to 50)
    }

    @Test
    @DisplayName("개수는 1건에서 200건 사이로 맞춰 묻음")
    fun clampsLimit() {
        mvc.perform(get("/notifications").param("limit", "0")).andExpect(status().isOk)
        mvc.perform(get("/notifications").param("limit", "999")).andExpect(status().isOk)

        assertThat(asked.map { it.second }).containsExactly(1, 200)
    }

    @Test
    @DisplayName("읽음 표시는 고른 알림만, 비워 보내면 본인의 알림 전부이며 고친 뒤의 목록을 돌려줌")
    fun marksRead() {
        mvc.perform(
                post("/notifications/read")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"ids":["n_2"]}""")
            )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.items[0].id").value("n_2"))
        mvc.perform(
                post("/notifications/read")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"ids":[]}""")
            )
            .andExpect(status().isOk)

        assertThat(readRequests).containsExactly(user to listOf("n_2"))
        assertThat(allReadBy).containsExactly(user)
    }
}
