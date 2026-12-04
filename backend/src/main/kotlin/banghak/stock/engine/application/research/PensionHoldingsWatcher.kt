package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.pension.PensionChangeKind
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.pension.PensionHoldingsDiff
import banghak.stock.core.domain.pension.PensionHoldingsSnapshot
import banghak.stock.core.port.PensionHoldingsChange
import banghak.stock.core.port.PensionHoldingsPort
import banghak.stock.core.port.PensionHoldingsStorePort
import banghak.stock.core.usecase.AnnounceUseCase
import banghak.stock.core.usecase.CheckPensionHoldingsUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.Duration
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 국민연금 보유 자료의 새 공개분을 찾아 저장하고 변화를 기록함.
 * 자료는 분기에 한 번 바뀌므로 출처를 하루에 한 번만 확인함.
 * 화면은 출처를 직접 부르지 않고 저장된 자료만 읽음.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class PensionHoldingsWatcher(
    private val sources: List<PensionHoldingsPort>,
    private val store: PensionHoldingsStorePort,
    private val announcer: AnnounceUseCase,
    private val clock: Clock,
) : CheckPensionHoldingsUseCase {
    @Volatile private var lastCheckedAt: Instant? = null

    override fun checkIfStale() {
        val last = lastCheckedAt
        if (last != null && Duration.between(last, clock.instant()) < CHECK_INTERVAL) return
        // 한 출처라도 받지 못했으면 확인한 것으로 치지 않아 다음 실행에서 다시 시도함
        if (sources.map(::check).all { it }) lastCheckedAt = clock.instant()
    }

    private fun check(source: PensionHoldingsPort): Boolean =
        try {
            val known = store.knownDatasetIds(source.source)
            val unseen =
                source
                    .catalog()
                    .filter { it.datasetId !in known }
                    .sortedWith(
                        compareBy<PensionDataset> { it.asOf }
                            .thenBy { it.publishedOn }
                            .thenBy { it.datasetId }
                    )
            // 처음 적재하는 지난 자료는 새 소식이 아니므로 변화로 기록하지 않음.
            // 모두 받은 뒤 한꺼번에 저장해, 도중에 끊기면 다음에도 처음 적재로 다시 시작하게 함
            if (known.isEmpty())
                store.saveBaseline(unseen.map { source.fetch(it, clock.instant()) })
            else unseen.forEach { saveWithChange(source, it) }
            true
        } catch (e: SecretMissingException) {
            // 연락처나 키가 없는 출처는 건너뛰되, 다른 출처의 확인을 막지 않게 확인한 것으로 침
            true
        } catch (e: DisclosureUnavailableException) {
            log.warn("국민연금 보유 자료({})를 받지 못했다: {}", source.source, e.message)
            false
        }

    private fun saveWithChange(source: PensionHoldingsPort, dataset: PensionDataset) {
        val snapshot = source.fetch(dataset, clock.instant())
        store.save(snapshot, changeOf(snapshot, store.previousFor(dataset)))
        log.info("국민연금의 새 보유 자료를 저장했다({} 기준 {}종목)", dataset.asOf, snapshot.holdings.size)
        announcer.pensionUpdated(dataset)
    }

    private fun changeOf(snapshot: PensionHoldingsSnapshot, previous: PensionHoldingsSnapshot?) =
        PensionHoldingsChange(
            kind =
                if (snapshot.dataset.isAmendment) PensionChangeKind.AMENDED
                else PensionChangeKind.NEW_FILING,
            previousDatasetId = previous?.dataset?.datasetId,
            detectedAt = snapshot.fetchedAt,
            // 종목을 더하기만 하는 정정은 보유 전체가 아니라 앞선 자료와 견줄 수 없음
            diff =
                previous
                    ?.takeUnless { snapshot.isPartial }
                    ?.let { PensionHoldingsDiff.between(it, snapshot) },
        )

    companion object {
        private val CHECK_INTERVAL: Duration = Duration.ofHours(24)
        private val log = LoggerFactory.getLogger(PensionHoldingsWatcher::class.java)
    }
}
