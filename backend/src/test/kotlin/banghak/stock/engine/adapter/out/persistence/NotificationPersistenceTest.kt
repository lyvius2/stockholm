package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.account.NotificationKind
import banghak.stock.core.domain.identity.Ulid
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.notification.Notification
import banghak.stock.core.domain.notification.NotificationDraft
import banghak.stock.core.domain.notification.NotificationLink
import banghak.stock.core.domain.notification.NotificationTarget
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.port.NotificationStorePort
import banghak.stock.support.EngineDatabaseTest
import com.zaxxer.hikari.HikariDataSource
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate

/** 알림이 SQLite에 사용자별로 남고, 조회·읽음·삭제가 본인의 알림 안에서만 일어남. */
class NotificationPersistenceTest : EngineDatabaseTest() {
    @Autowired private lateinit var store: NotificationStorePort
    @Autowired private lateinit var engineWriteDataSource: HikariDataSource

    private val write by lazy { JdbcTemplate(engineWriteDataSource) }
    private val at = Instant.parse("2026-12-04T03:00:00Z")
    private val walter = TradingFixtures.user
    private val jimin = UserId.from(Ulid.of(at, ByteArray(10) { 7 }))

    @BeforeEach
    fun clearTable() {
        write.update("delete from notification")
    }

    @Test
    @DisplayName("저장한 알림은 가리키는 곳까지 그대로 읽히고, 같은 사용자·종류·키는 한 번만 남으며 다른 사용자는 따로 남음")
    fun roundTripAndDedupe() {
        val linked =
            notification(
                "n_1",
                walter,
                "k1",
                link =
                    NotificationLink(NotificationTarget.STOCK_DISCLOSURES, TradingFixtures.samsung),
            )

        assertThat(store.saveIfNew(linked)).isTrue()
        assertThat(store.saveIfNew(notification("n_2", walter, "k1"))).isFalse()
        assertThat(store.saveIfNew(notification("n_3", jimin, "k1"))).isTrue()
        assertThat(
                store.saveIfNew(
                    notification("n_4", walter, "k1").let {
                        it.copy(draft = it.draft.copy(kind = NotificationKind.FILL))
                    }
                )
            )
            .isTrue()

        assertThat(store.recent(walter, 10).map { it.id }).containsExactlyInAnyOrder("n_1", "n_4")
        assertThat(store.recent(walter, 10).first { it.id == "n_1" }).isEqualTo(linked)
        assertThat(store.recent(jimin, 10).map { it.id }).containsExactly("n_3")
    }

    @Test
    @DisplayName("목록은 최근 것부터 정해진 수만큼 주고, 읽음 표시는 본인의 알림에만 되며 이미 읽은 알림의 읽은 시각은 바뀌지 않음")
    fun recentOrderAndRead() {
        store.saveIfNew(notification("n_1", walter, "k1", createdAt = at))
        store.saveIfNew(notification("n_2", walter, "k2", createdAt = at.plusSeconds(1)))
        store.saveIfNew(notification("n_3", jimin, "k1", createdAt = at.plusSeconds(2)))

        assertThat(store.recent(walter, 1).map { it.id }).containsExactly("n_2")
        assertThat(store.unreadCount(walter)).isEqualTo(2)

        store.markRead(jimin, listOf("n_1", "n_2"), at.plusSeconds(10))
        assertThat(store.unreadCount(walter)).isEqualTo(2)

        store.markRead(walter, listOf("n_1"), at.plusSeconds(10))
        store.markAllRead(walter, at.plusSeconds(20))
        assertThat(store.unreadCount(walter)).isZero()
        assertThat(store.recent(walter, 10).map { it.readAt })
            .containsExactly(at.plusSeconds(20), at.plusSeconds(10))
        assertThat(store.unreadCount(jimin)).isEqualTo(1)
    }

    @Test
    @DisplayName("오래된 알림 삭제는 정확히 기준 시각의 알림을 남기고 그보다 앞선 본인의 알림만 지움")
    fun deletesOlderThanCutoff() {
        store.saveIfNew(notification("n_1", walter, "k1", createdAt = at.minusSeconds(1)))
        store.saveIfNew(notification("n_2", walter, "k2", createdAt = at))
        store.saveIfNew(notification("n_3", jimin, "k1", createdAt = at.minusSeconds(1)))

        store.deleteOlderThan(walter, at)

        assertThat(store.recent(walter, 10).map { it.id }).containsExactly("n_2")
        assertThat(store.recent(jimin, 10).map { it.id }).containsExactly("n_3")
    }

    private fun notification(
        id: String,
        userId: UserId,
        key: String,
        createdAt: Instant = at,
        link: NotificationLink? = null,
    ) =
        Notification(
            id,
            NotificationDraft(
                userId,
                NotificationKind.DISCLOSURE,
                key,
                "악재 공시 · 삼성전자",
                "유상증자결정",
                link,
            ),
            createdAt,
        )
}
