package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.knowledge.UsCompany
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.UsCompanyDirectoryPort
import banghak.stock.core.port.UsCompanyDirectoryStorePort
import banghak.stock.support.MutableClock
import java.time.Duration
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class UsCompanyDirectorySyncTest {
    private val clock = MutableClock(Instant.parse("2026-12-01T01:00:00Z"))
    private val apple = UsCompany("0000320193", Symbol(Market.US, "AAPL"), "Apple Inc.")
    private var failure: RuntimeException? = null
    private var companies = listOf(apple)
    private var fetchCount = 0
    private val source =
        object : UsCompanyDirectoryPort {
            override fun companies(): List<UsCompany> {
                fetchCount++
                failure?.let { throw it }
                return companies
            }
        }
    private val store =
        object : UsCompanyDirectoryStorePort {
            var saved: List<UsCompany> = emptyList()
            var syncedAt: Instant? = null

            override fun replace(companies: List<UsCompany>, at: Instant) {
                saved = companies
                syncedAt = at
            }

            override fun cikOf(symbol: Symbol): String? =
                saved.firstOrNull { it.symbol == symbol }?.cik

            override fun lastSyncedAt(): Instant? = syncedAt
        }
    private val sync = UsCompanyDirectorySync(source, store, clock)

    @Test
    @DisplayName("한 번도 받지 않았으면 받고, 그 뒤로는 하루가 되기 전까지 다시 받지 않음")
    fun syncsDaily() {
        sync.syncIfStale()
        clock.advance(Duration.ofDays(1).minusMillis(1))
        sync.syncIfStale()
        assertThat(fetchCount).isEqualTo(1)

        clock.advance(Duration.ofMillis(1))
        sync.syncIfStale()

        assertThat(fetchCount).isEqualTo(2)
        assertThat(store.cikOf(apple.symbol)).isEqualTo("0000320193")
    }

    @Test
    @DisplayName("받지 못했거나 연락처가 없거나 빈 목록이면 지난 대응을 그대로 둠")
    fun keepsPreviousOnFailure() {
        sync.syncIfStale()
        val syncedAt = store.syncedAt
        clock.advance(Duration.ofDays(2))

        failure = DisclosureUnavailableException("SEC가 티커 파일을 주지 않았습니다: HTTP 403")
        sync.syncIfStale()
        failure = SecretMissingException("SEC에 밝힐 연락처 이메일이 설정되어 있지 않습니다")
        sync.syncIfStale()
        failure = null
        companies = emptyList()
        sync.syncIfStale()

        assertThat(store.saved).containsExactly(apple)
        assertThat(store.syncedAt).isEqualTo(syncedAt)
    }
}
