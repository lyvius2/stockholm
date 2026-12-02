package banghak.stock.core.domain.pension

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 앞선 자료와 견준 한 종목의 상태.
 * 앞선 자료가 없거나 어느 한쪽의 주식 수를 모르면 [UNKNOWN].
 */
enum class HoldingStatus {
    NEW,
    INCREASED,
    DECREASED,
    UNCHANGED,
    SOLD_OUT,
    UNKNOWN,
}

/**
 * 화면에 보일 보유 종목 한 줄.
 *
 * @param sharesChange 주식 수 증감 비율(0.25는 25% 증가). 견줄 수 없으면 null
 */
data class HoldingRow(
    val holding: PensionHolding,
    val status: HoldingStatus,
    val sharesChange: BigDecimal?,
)

/**
 * 지금 유효한 자료를 그 앞 기준일의 자료와 견준 결과.
 *
 * @param previous 견준 앞선 자료. 없으면 null이고 모든 줄이 [HoldingStatus.UNKNOWN]임
 * @param rows 지금 보유한 종목(평가액이 큰 순)
 * @param soldOut 앞선 자료에는 있었지만 지금은 없는 종목(앞선 자료의 값)
 */
data class PensionHoldingsReport(
    val current: PensionHoldingsSnapshot,
    val previous: PensionDataset?,
    val rows: List<HoldingRow>,
    val soldOut: List<HoldingRow>,
) {
    companion object {
        private const val RATIO_SCALE = 6

        fun of(
            current: PensionHoldingsSnapshot,
            previous: PensionHoldingsSnapshot?,
        ): PensionHoldingsReport {
            val before = previous?.holdings.orEmpty().associateBy { it.key }
            val held = current.holdings.map { it.key }.toSet()
            return PensionHoldingsReport(
                current = current,
                previous = previous?.dataset,
                rows =
                    current.holdings
                        .sortedBy { it.rank }
                        .map { rowOf(it, before[it.key], previous != null) },
                soldOut =
                    before.values
                        .filter { it.key !in held }
                        .sortedBy { it.rank }
                        .map { HoldingRow(it, HoldingStatus.SOLD_OUT, null) },
            )
        }

        private fun rowOf(
            holding: PensionHolding,
            before: PensionHolding?,
            hasPrevious: Boolean,
        ): HoldingRow {
            if (!hasPrevious) return HoldingRow(holding, HoldingStatus.UNKNOWN, null)
            if (before == null) return HoldingRow(holding, HoldingStatus.NEW, null)
            val from = before.shares
            val to = holding.shares
            if (from == null || to == null || from.signum() == 0)
                return HoldingRow(holding, HoldingStatus.UNKNOWN, null)
            val change = (to - from).divide(from, RATIO_SCALE, RoundingMode.HALF_UP)
            val status =
                when (change.signum()) {
                    1 -> HoldingStatus.INCREASED
                    -1 -> HoldingStatus.DECREASED
                    else -> HoldingStatus.UNCHANGED
                }
            return HoldingRow(holding, status, change)
        }
    }
}
