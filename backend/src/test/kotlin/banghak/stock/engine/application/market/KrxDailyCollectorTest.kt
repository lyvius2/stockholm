package banghak.stock.engine.application.market

import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.market.KrxBoard
import banghak.stock.core.domain.market.KrxEtfDaily
import banghak.stock.core.domain.market.KrxIndexDaily
import banghak.stock.core.domain.market.KrxIndexFamily
import banghak.stock.core.domain.market.KrxStockDaily
import banghak.stock.core.port.KrxDailyPort
import banghak.stock.core.port.KrxDailyStorePort
import banghak.stock.support.MutableClock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class KrxDailyCollectorTest {
    // 한국 시간 2026-12-02(수) 08:00
    private val clock = MutableClock(Instant.parse("2026-12-01T23:00:00Z"))
    private val tuesday = LocalDate.of(2026, 12, 1)
    private val source = ScriptedKrx()
    private val store = MemoryKrxStore()
    private val collector = KrxDailyCollector(source, store, clock)

    @Test
    @DisplayName("어제까지 열흘 중 평일만, 오래된 날부터 받고 오늘은 묻지 않음")
    fun asksRecentWeekdaysOldestFirst() {
        collector.collectMissing()

        val asked = source.stockRequests.map { it.second }.distinct()
        assertThat(asked)
            .containsExactly(
                LocalDate.of(2026, 11, 23),
                LocalDate.of(2026, 11, 24),
                LocalDate.of(2026, 11, 25),
                LocalDate.of(2026, 11, 26),
                LocalDate.of(2026, 11, 27),
                LocalDate.of(2026, 11, 30),
                tuesday,
            )
        assertThat(source.stockRequests.map { it.first }.distinct())
            .containsExactlyElementsOf(KrxBoard.entries)
    }

    @Test
    @DisplayName("과거 적재는 시작일부터 어제까지의 받지 않은 평일을 오래된 날부터 받고, 다시 부르면 받은 날은 건너뜀")
    fun backfillsFromGivenDayAndResumes() {
        val monday = LocalDate.of(2026, 11, 2)
        source.available += listOf(monday, monday.plusDays(1), tuesday)

        collector.backfill(monday)

        // 첫 훑기는 오래된 날부터 22일을 묻고, 저장한 날이 있었으므로 남은 19일을 한 번 더 훑음
        val firstPass = source.stockRequests.map { it.second }.distinct()
        assertThat(firstPass.first()).isEqualTo(monday)
        assertThat(firstPass.last()).isEqualTo(tuesday)
        assertThat(firstPass).hasSize(22).isSorted()
        assertThat(source.stockRequests.count { it.first == KrxBoard.KOSPI }).isEqualTo(22 + 19)
        assertThat(store.stocks.map { it.day }.distinct())
            .containsExactly(monday, monday.plusDays(1), tuesday)

        source.stockRequests.clear()
        collector.backfill(monday)
        assertThat(source.stockRequests.map { it.second }.distinct())
            .hasSize(19)
            .doesNotContain(monday, tuesday)
    }

    @Test
    @DisplayName("과거 적재는 처음에 비어 있던 거래일을 다시 훑어 채우고, 새로 저장되는 날이 없으면 끝냄")
    fun backfillRetriesDaysThatWereEmptyAtFirst() {
        val monday = LocalDate.of(2026, 11, 30)
        source.available += monday
        source.emptyOnce += tuesday

        collector.backfill(monday)

        assertThat(store.stocks.map { it.day }.distinct()).containsExactly(monday, tuesday)
        // 첫 훑기 2일(월 저장·화 비어 있음) → 둘째 훑기 1일(화 저장) → 남은 날이 없어 셋째 훑기는 묻지 않음
        assertThat(source.stockRequests.count { it.first == KrxBoard.KOSPI }).isEqualTo(3)
    }

    @Test
    @DisplayName("자료가 있는 날은 지수·ETF·주식을 모두 저장하고 다음부터 묻지 않음")
    fun savesAvailableDayOnce() {
        source.available += tuesday
        collector.collectMissing()

        assertThat(store.stocks.map { it.day }.distinct()).containsExactly(tuesday)
        assertThat(store.etfs).hasSize(1)
        assertThat(store.indexes).hasSize(KrxIndexFamily.entries.size)

        source.stockRequests.clear()
        clock.advance(Duration.ofHours(7))
        collector.collectMissing()
        assertThat(source.stockRequests.map { it.second }).doesNotContain(tuesday)
    }

    @Test
    @DisplayName("한쪽 시장이나 ETF가 비어 있으면 그날은 아무것도 저장하지 않고 받지 않은 날로 남김")
    fun partialDayIsNotSaved() {
        source.available += tuesday
        source.missingBoards += KrxBoard.KOSDAQ
        collector.collectMissing()
        assertThat(store.stocks).isEmpty()
        assertThat(store.indexes).isEmpty()

        source.missingBoards.clear()
        source.isEtfEmpty = true
        clock.advance(Duration.ofHours(6))
        collector.collectMissing()
        assertThat(store.stocks).isEmpty()

        source.isEtfEmpty = false
        source.missingFamilies += KrxIndexFamily.KRX
        clock.advance(Duration.ofHours(6))
        collector.collectMissing()
        assertThat(store.stocks).isEmpty()

        source.missingFamilies.clear()
        clock.advance(Duration.ofHours(6))
        collector.collectMissing()
        assertThat(store.stocks.map { it.code }).containsExactlyInAnyOrder("KOSPI", "KOSDAQ")
    }

    @Test
    @DisplayName("한 날을 받지 못해도 그 뒤의 날은 받아 저장함")
    fun failedDayDoesNotBlockLaterDays() {
        val monday = LocalDate.of(2026, 11, 30)
        source.available += listOf(monday, tuesday)
        source.failingDays += monday

        collector.collectMissing()

        assertThat(store.stocks.map { it.day }.distinct()).containsExactly(tuesday)
    }

    @Test
    @DisplayName("비어 있던 날은 여섯 시간이 되기 전에는 다시 묻지 않고, 여섯 시간이 되면 다시 물음")
    fun retriesEmptyDaysAfterSixHours() {
        collector.collectMissing()
        source.stockRequests.clear()

        clock.advance(Duration.ofHours(6).minusMillis(1))
        collector.collectMissing()
        assertThat(source.stockRequests).isEmpty()

        clock.advance(Duration.ofMillis(1))
        source.available += tuesday
        collector.collectMissing()
        assertThat(store.stocks.map { it.day }.distinct()).containsExactly(tuesday)
    }

    @Test
    @DisplayName("도중에 받지 못한 날은 주식 시세가 저장되지 않아 다음 실행에서 처음부터 다시 받고, 키가 없으면 조용히 건너뜀")
    fun failedDayIsRetriedFromScratch() {
        source.available += tuesday
        source.isEtfFailing = true
        collector.collectMissing()
        assertThat(store.stocks).isEmpty()

        source.isEtfFailing = false
        collector.collectMissing()
        assertThat(store.stocks).isNotEmpty()

        source.isKeyMissing = true
        clock.advance(Duration.ofDays(1))
        collector.collectMissing()
        assertThat(store.stocks.map { it.day }.distinct()).containsExactly(tuesday)
    }

    private class ScriptedKrx : KrxDailyPort {
        val available = mutableSetOf<LocalDate>()

        // 처음 한 번만 비어 있다가 다음부터 자료가 있는 날(거래소가 거래일에 가끔 빈 응답을 주는 경우)
        val emptyOnce = mutableSetOf<LocalDate>()
        val missingBoards = mutableSetOf<KrxBoard>()
        val missingFamilies = mutableSetOf<KrxIndexFamily>()
        val failingDays = mutableSetOf<LocalDate>()
        var isEtfEmpty = false
        val stockRequests = mutableListOf<Pair<KrxBoard, LocalDate>>()
        var isEtfFailing = false
        var isKeyMissing = false

        override fun stocks(board: KrxBoard, day: LocalDate): List<KrxStockDaily> {
            if (isKeyMissing) throw SecretMissingException("KRX 키가 등록되어 있지 않습니다")
            stockRequests += board to day
            if (emptyOnce.remove(day)) {
                available += day
                return emptyList()
            }
            if (day !in available || board in missingBoards) return emptyList()
            return listOf(
                KrxStockDaily(board.name, day, null, null, null, null, null, null, null, null)
            )
        }

        override fun etfs(day: LocalDate): List<KrxEtfDaily> {
            if (isEtfFailing) throw MarketDataUnavailableException("KRX에 연결하지 못했습니다")
            if (isEtfEmpty) return emptyList()
            return listOf(KrxEtfDaily("069500", day, null, null, null, null, null, null))
        }

        override fun indexes(family: KrxIndexFamily, day: LocalDate): List<KrxIndexDaily> {
            if (day in failingDays) throw MarketDataUnavailableException("KRX에 연결하지 못했습니다")
            if (family in missingFamilies) return emptyList()
            return listOf(
                KrxIndexDaily(family.name, "지수", day, null, null, null, null, null, null, null)
            )
        }
    }

    private class MemoryKrxStore : KrxDailyStorePort {
        val stocks = mutableListOf<KrxStockDaily>()
        val etfs = mutableListOf<KrxEtfDaily>()
        val indexes = mutableListOf<KrxIndexDaily>()

        override fun saveStocks(rows: List<KrxStockDaily>, at: Instant) {
            stocks += rows
        }

        override fun stockCloses(code: String, from: LocalDate, to: LocalDate) =
            java.util.TreeMap<LocalDate, java.math.BigDecimal>()

        override fun saveEtfs(rows: List<KrxEtfDaily>, at: Instant) {
            etfs += rows
        }

        override fun saveIndexes(rows: List<KrxIndexDaily>, at: Instant) {
            indexes += rows
        }

        override fun collectedDays(from: LocalDate, to: LocalDate): Set<LocalDate> =
            stocks.map { it.day }.filter { !it.isBefore(from) && !it.isAfter(to) }.toSet()
    }
}
