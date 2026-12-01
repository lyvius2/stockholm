package banghak.stock.engine.application.market

import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.support.MutableClock
import banghak.stock.support.fakes.ScriptedAdministrativeIssues
import java.time.Duration
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class AdministrativeIssueServiceTest {
    private val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))
    private val source = ScriptedAdministrativeIssues(clock)
    private val service = AdministrativeIssueService(source, clock)
    private val samsung = Symbol(Market.KR, "005930")
    private val flagged = Symbol(Market.KR, "001570")

    @Test
    @DisplayName("한 번도 받지 못했으면 모름으로 답하고, 받은 뒤에는 지정 여부를 답함")
    fun unknownUntilFirstFetch() {
        assertThat(service.isAdministrative(flagged)).isNull()

        service.refreshIfStale()

        assertThat(service.isAdministrative(flagged)).isTrue()
        assertThat(service.isAdministrative(samsung)).isFalse()
    }

    @Test
    @DisplayName("받은 지 여섯 시간이 안 됐으면 다시 받지 않고, 여섯 시간이 되면 다시 받음")
    fun refreshesEverySixHours() {
        service.refreshIfStale()
        clock.advance(Duration.ofHours(6).minusMillis(1))
        service.refreshIfStale()
        assertThat(source.fetchCount).isEqualTo(1)

        clock.advance(Duration.ofMillis(1))
        service.refreshIfStale()

        assertThat(source.fetchCount).isEqualTo(2)
    }

    @Test
    @DisplayName("받지 못하면 지난 사본으로 계속 답하되, 48시간이 되면 모름으로 바뀜")
    fun keepsLastSnapshotUntilItExpires() {
        service.refreshIfStale()
        source.isUnavailable = true

        clock.advance(Duration.ofHours(48).minusMillis(1))
        service.refreshIfStale()
        assertThat(service.isAdministrative(flagged)).isTrue()

        clock.advance(Duration.ofMillis(1))
        service.refreshIfStale()
        assertThat(service.isAdministrative(flagged)).isNull()
        assertThat(service.isAdministrative(samsung)).isNull()
    }
}
