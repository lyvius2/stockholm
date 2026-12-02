package banghak.stock.core.port

import banghak.stock.core.domain.pension.PensionChangeKind
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.pension.PensionHoldingsDiff
import banghak.stock.core.domain.pension.PensionHoldingsSnapshot
import banghak.stock.core.domain.pension.PensionSource
import java.time.Instant

/**
 * 국민연금 해외주식 보유 자료의 출처 하나.
 * 연락처나 키가 없으면 SecretMissingException, 받지 못하면 DisclosureUnavailableException을 던짐.
 */
interface PensionHoldingsPort {
    val source: PensionSource

    /** 출처가 지금까지 공개한 자료 목록. */
    fun catalog(): List<PensionDataset>

    /**
     * 한 자료의 보유 종목 전체.
     * 같은 종목이 여러 줄이면 합쳐 평가액이 큰 순으로 순위를 매김.
     */
    fun fetch(dataset: PensionDataset, fetchedAt: Instant): PensionHoldingsSnapshot
}

/**
 * 새 자료에서 감지한 변화.
 * 알림의 원천임.
 *
 * @param diff 앞선 자료와의 차이. 비교할 앞선 자료가 없으면 null
 */
data class PensionHoldingsChange(
    val kind: PensionChangeKind,
    val previousDatasetId: String?,
    val detectedAt: Instant,
    val diff: PensionHoldingsDiff?,
)

/**
 * 국민연금 보유 자료의 저장소.
 * 설치 공용 캐시임.
 */
interface PensionHoldingsStorePort {
    fun knownDatasetIds(source: PensionSource): Set<String>

    /** 한 출처의 가장 최근 기준일 자료 중 지금 유효한 것. */
    fun current(source: PensionSource): PensionHoldingsSnapshot?

    /**
     * 새 자료와 견줄 앞선 자료.
     * 같은 기준일의 유효한 자료가 있으면(정정) 그것을, 없으면 그보다 앞선 기준일 중 가장 가까운 유효한 자료를 돌려줌.
     */
    fun previousFor(dataset: PensionDataset): PensionHoldingsSnapshot?

    /**
     * 처음 적재하는 지난 자료를 한꺼번에 저장함.
     * 하나라도 저장하지 못하면 아무것도 남기지 않음.
     */
    fun saveBaseline(snapshots: List<PensionHoldingsSnapshot>)

    /**
     * 자료를 저장하고 같은 기준일의 앞선 자료를 지난 판본으로 돌림.
     *
     * @param change 함께 남길 변화 기록. 처음 한꺼번에 적재할 때는 null
     */
    fun save(snapshot: PensionHoldingsSnapshot, change: PensionHoldingsChange?)
}
