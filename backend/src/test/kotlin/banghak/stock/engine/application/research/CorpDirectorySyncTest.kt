package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.knowledge.KrCorp
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.CorpDirectoryPort
import banghak.stock.core.port.CorpDirectoryStorePort
import banghak.stock.support.MutableClock
import java.time.Duration
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class CorpDirectorySyncTest {
    private val clock = MutableClock(Instant.parse("2026-12-01T01:00:00Z"))
    private val samsung =
        KrCorp("00126380", Symbol(Market.KR, "005930"), "삼성전자", "SAMSUNG ELECTRONICS")
    private var failure: RuntimeException? = null
    private var corps = listOf(samsung)
    private var fetchCount = 0
    private val source =
        object : CorpDirectoryPort {
            override fun listedCorps(): List<KrCorp> {
                fetchCount++
                failure?.let { throw it }
                return corps
            }
        }
    private val store =
        object : CorpDirectoryStorePort {
            var saved: List<KrCorp> = emptyList()
            var syncedAt: Instant? = null

            override fun replace(corps: List<KrCorp>, at: Instant) {
                saved = corps
                syncedAt = at
            }

            override fun corpCodeOf(symbol: Symbol): String? =
                saved.firstOrNull { it.symbol == symbol }?.corpCode

            override fun lastSyncedAt(): Instant? = syncedAt
        }
    private val sync = CorpDirectorySync(source, store, clock)

    @Test
    @DisplayName("한 번도 받지 않았으면 받고, 그 뒤로는 일주일이 되기 전까지 다시 받지 않음")
    fun syncsWeekly() {
        sync.syncIfStale()
        clock.advance(Duration.ofDays(7).minusMillis(1))
        sync.syncIfStale()
        assertThat(fetchCount).isEqualTo(1)

        clock.advance(Duration.ofMillis(1))
        sync.syncIfStale()

        assertThat(fetchCount).isEqualTo(2)
        assertThat(store.syncedAt).isEqualTo(clock.instant())
        assertThat(store.corpCodeOf(samsung.symbol)).isEqualTo("00126380")
    }

    @Test
    @DisplayName("받지 못했거나 키가 없거나 빈 목록이면 지난 대응을 그대로 두고 다음 확인에서 다시 시도함")
    fun keepsPreviousOnFailure() {
        sync.syncIfStale()
        val syncedAt = store.syncedAt
        clock.advance(Duration.ofDays(8))

        failure = DisclosureUnavailableException("DART가 점검 중입니다")
        sync.syncIfStale()
        failure = SecretMissingException("DART 키가 등록되어 있지 않습니다")
        sync.syncIfStale()
        failure = null
        corps = emptyList()
        sync.syncIfStale()

        assertThat(fetchCount).isEqualTo(4)
        assertThat(store.saved).containsExactly(samsung)
        assertThat(store.syncedAt).isEqualTo(syncedAt)
    }
}
