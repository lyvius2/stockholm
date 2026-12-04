package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.pension.PensionChangeKind
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.pension.PensionHolding
import banghak.stock.core.domain.pension.PensionHoldingsSnapshot
import banghak.stock.core.domain.pension.PensionSource
import banghak.stock.core.port.PensionHoldingsChange
import banghak.stock.core.port.PensionHoldingsPort
import banghak.stock.core.port.PensionHoldingsStorePort
import banghak.stock.support.MutableClock
import banghak.stock.support.fakes.RecordingAnnouncer
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class PensionHoldingsWatcherTest {
    private val clock = MutableClock(Instant.parse("2026-11-13T00:00:00Z"))
    private val june = dataset("q2", LocalDate.of(2026, 6, 30), LocalDate.of(2026, 8, 13))
    private val september = dataset("q3", LocalDate.of(2026, 9, 30), LocalDate.of(2026, 11, 12))
    private val source = ScriptedPension()
    private val store = MemoryPensionStore()
    private val announcer = RecordingAnnouncer()
    private val watcher = PensionHoldingsWatcher(listOf(source), store, announcer, clock)

    @Test
    @DisplayName("처음에는 지난 자료를 기준일 순으로 모두 저장하되 변화로 기록하지 않음")
    fun firstLoadIsBaseline() {
        source.datasets = listOf(september, june)

        watcher.checkIfStale()

        assertThat(store.saved.map { it.dataset.datasetId }).containsExactly("q2", "q3")
        assertThat(store.changes).isEmpty()
    }

    @Test
    @DisplayName("그 뒤에 나온 새 보고서는 앞선 자료와의 차이를 붙여 변화로 기록하고 알리며, 정정 보고서는 정정으로 기록하고 알림")
    fun newFilingAndAmendment() {
        source.datasets = listOf(june)
        watcher.checkIfStale()

        clock.advance(Duration.ofHours(24))
        source.datasets = listOf(june, september)
        source.shares["q3"] = "150"
        watcher.checkIfStale()

        val change = store.changes.single()
        assertThat(change.kind).isEqualTo(PensionChangeKind.NEW_FILING)
        assertThat(change.previousDatasetId).isEqualTo("q2")
        assertThat(change.diff?.topMovers?.single()?.sharesChange).isEqualByComparingTo("0.5")

        clock.advance(Duration.ofHours(24))
        source.datasets =
            listOf(june, september, september.copy(datasetId = "q3a", isAmendment = true))
        watcher.checkIfStale()
        assertThat(store.changes.last().kind).isEqualTo(PensionChangeKind.AMENDED)
        // 처음 적재한 지난 자료는 알리지 않고, 그 뒤의 새 보고서와 정정 보고서만 알림
        assertThat(announcer.pensionDatasets.map { it.datasetId }).containsExactly("q3", "q3a")
    }

    @Test
    @DisplayName("처음 적재가 도중에 끊기면 아무것도 저장하지 않아, 다음에도 처음 적재로 다시 시작하고 변화를 기록하지 않음")
    fun interruptedFirstLoadStaysBaseline() {
        source.datasets = listOf(june, september)
        source.failingDatasetId = "q3"
        watcher.checkIfStale()
        assertThat(store.saved).isEmpty()

        source.failingDatasetId = null
        watcher.checkIfStale()

        assertThat(store.saved).hasSize(2)
        assertThat(store.changes).isEmpty()
    }

    @Test
    @DisplayName("지난 분기의 정정 보고서는 최신 분기가 아니라 같은 기준일의 앞선 자료와 견줌")
    fun olderQuarterAmendmentComparesWithSameQuarter() {
        source.datasets = listOf(june, september)
        source.shares["q3"] = "900"
        watcher.checkIfStale()

        clock.advance(Duration.ofHours(24))
        source.datasets = listOf(june, september, june.copy(datasetId = "q2a", isAmendment = true))
        source.shares["q2a"] = "110"
        watcher.checkIfStale()

        val change = store.changes.single()
        assertThat(change.kind).isEqualTo(PensionChangeKind.AMENDED)
        assertThat(change.previousDatasetId).isEqualTo("q2")
        assertThat(change.diff?.topMovers?.single()?.sharesChange).isEqualByComparingTo("0.1")
    }

    @Test
    @DisplayName("확인한 지 24시간이 되기 전에는 출처를 다시 부르지 않고, 받지 못했을 때는 다음 실행에서 바로 다시 시도함")
    fun checksDailyAndRetriesFailures() {
        source.datasets = listOf(june)
        watcher.checkIfStale()
        clock.advance(Duration.ofHours(24).minusMillis(1))
        watcher.checkIfStale()
        assertThat(source.catalogCalls).isEqualTo(1)

        clock.advance(Duration.ofMillis(1))
        source.failure = DisclosureUnavailableException("SEC가 자료를 주지 않았습니다: HTTP 503")
        watcher.checkIfStale()
        source.failure = null
        watcher.checkIfStale()

        assertThat(source.catalogCalls).isEqualTo(3)
    }

    @Test
    @DisplayName("연락처가 없는 출처는 조용히 건너뛰고 하루 뒤에 다시 봄")
    fun missingContactIsSkipped() {
        source.failure = SecretMissingException("SEC에 밝힐 연락처 이메일이 설정되어 있지 않습니다")
        watcher.checkIfStale()
        watcher.checkIfStale()

        assertThat(source.catalogCalls).isEqualTo(1)
        assertThat(store.saved).isEmpty()
    }

    private fun dataset(id: String, asOf: LocalDate, publishedOn: LocalDate) =
        PensionDataset(PensionSource.EDGAR_13F, id, asOf, publishedOn, "13F-HR")

    private inner class ScriptedPension : PensionHoldingsPort {
        override val source = PensionSource.EDGAR_13F
        var datasets: List<PensionDataset> = emptyList()
        val shares = mutableMapOf<String, String>()
        var failure: RuntimeException? = null
        var catalogCalls = 0

        override fun catalog(): List<PensionDataset> {
            catalogCalls++
            failure?.let { throw it }
            return datasets
        }

        var failingDatasetId: String? = null

        override fun fetch(dataset: PensionDataset, fetchedAt: Instant): PensionHoldingsSnapshot {
            if (dataset.datasetId == failingDatasetId)
                throw DisclosureUnavailableException("SEC가 자료를 주지 않았습니다")
            return snapshotOf(dataset, fetchedAt)
        }

        private fun snapshotOf(dataset: PensionDataset, fetchedAt: Instant) =
            PensionHoldingsSnapshot(
                dataset,
                listOf(
                    PensionHolding(
                        1,
                        "APPLE INC",
                        "037833100",
                        BigDecimal(shares[dataset.datasetId] ?: "100"),
                        Money.of("1000", Currency.USD),
                    )
                ),
                fetchedAt,
            )
    }

    private class MemoryPensionStore : PensionHoldingsStorePort {
        val saved = mutableListOf<PensionHoldingsSnapshot>()
        val changes = mutableListOf<PensionHoldingsChange>()

        override fun knownDatasetIds(source: PensionSource): Set<String> =
            saved.map { it.dataset.datasetId }.toSet()

        override fun current(source: PensionSource): PensionHoldingsSnapshot? = saved.maxByOrNull {
            it.dataset.asOf
        }

        override fun previousFor(dataset: PensionDataset): PensionHoldingsSnapshot? {
            val others = saved.filter { it.dataset.datasetId != dataset.datasetId }
            return others.lastOrNull { it.dataset.asOf == dataset.asOf }
                ?: others.filter { it.dataset.asOf < dataset.asOf }.maxByOrNull { it.dataset.asOf }
        }

        override fun saveBaseline(snapshots: List<PensionHoldingsSnapshot>) {
            saved += snapshots
        }

        override fun save(snapshot: PensionHoldingsSnapshot, change: PensionHoldingsChange?) {
            saved += snapshot
            change?.let { changes += it }
        }
    }
}
