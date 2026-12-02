package banghak.stock.core.domain.pension

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.money.Percent
import java.math.BigDecimal
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.util.HexFormat

/**
 * 국민연금 해외주식 보유 자료의 출처.
 * 13F는 분기·미국 상장분, 연간 자료는 전 지역임.
 */
enum class PensionSource {
    EDGAR_13F,
    ODCLOUD_ANNUAL,
}

/**
 * 출처가 공개한 보유 자료 한 건(13F 보고서 하나 또는 연간 데이터셋 하나).
 *
 * @param datasetId 출처에서의 식별자(13F는 접수번호)
 * @param asOf 보유 기준일(분기 말·연말)
 * @param publishedOn 출처가 공개한 날
 * @param isAmendment 같은 기준일의 앞선 자료를 고친 정정 보고서면 true
 */
data class PensionDataset(
    val source: PensionSource,
    val datasetId: String,
    val asOf: LocalDate,
    val publishedOn: LocalDate,
    val title: String,
    val isAmendment: Boolean = false,
) {
    init {
        if (datasetId.isBlank()) throw InvalidValueException("보유 자료의 식별자가 비어 있습니다")
        if (publishedOn.isBefore(asOf)) throw InvalidValueException("공개일이 기준일보다 앞섭니다")
    }
}

/**
 * 보유 종목 한 줄.
 *
 * @param rank 평가액이 큰 순서(1부터)
 * @param cusip 미국 증권 식별자. 연간 자료에는 없음
 * @param shares 주식 수. 출처가 주지 않으면 null
 * @param weight 자산군 안에서의 비중. 13F에는 없음
 * @param stake 지분율. 13F에는 없음
 */
data class PensionHolding(
    val rank: Int,
    val companyName: String,
    val cusip: String?,
    val shares: BigDecimal?,
    val valuation: Money,
    val weight: Percent? = null,
    val stake: Percent? = null,
) {
    init {
        if (rank < 1) throw InvalidValueException("순위는 1부터입니다")
        if (companyName.isBlank()) throw InvalidValueException("회사 이름이 비어 있습니다")
    }

    /**
     * 다른 자료의 같은 종목과 맞춰 볼 때의 키.
     * 13F는 CUSIP, 그 밖에는 정리한 회사 이름임.
     */
    val key: String
        get() = cusip ?: companyName.uppercase().replace(NOT_ALPHANUMERIC, "")

    companion object {
        private val NOT_ALPHANUMERIC = Regex("[^A-Z0-9가-힣]")
    }
}

/**
 * 한 자료의 보유 종목 전체.
 *
 * @param isPartial 앞선 보고서에 종목을 더하기만 하는 정정이라 보유 전체가 아니면 true. 이런 자료는 앞선 자료를 대신하지 않음
 * @property contentHash 종목 구성의 해시. 같은 자료를 다시 받았을 때 내용이 바뀌었는지 가리는 데 사용함
 */
data class PensionHoldingsSnapshot(
    val dataset: PensionDataset,
    val holdings: List<PensionHolding>,
    val fetchedAt: Instant,
    val isPartial: Boolean = false,
) {
    val contentHash: String = hashOf(holdings)

    val totalValuation: Money?
        get() = holdings.map { it.valuation }.reduceOrNull(Money::plus)

    companion object {
        /** 줄의 순서와 순위에 상관없이 종목·주식 수·평가액이 같으면 같은 값을 냄. */
        fun hashOf(holdings: List<PensionHolding>): String {
            val canonical =
                holdings
                    .map {
                        "${it.key}|${it.shares?.stripTrailingZeros()?.toPlainString()}|${it.valuation.amount.toPlainString()}|${it.valuation.currency}"
                    }
                    .sorted()
                    .joinToString("\n")
            return HexFormat.of()
                .formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray()))
        }
    }
}

/**
 * 두 자료 사이의 한 종목 변화.
 *
 * @param sharesChange 주식 수 증감 비율(0.25는 25% 증가). 어느 한쪽에 주식 수가 없으면 null
 */
data class HoldingChange(
    val before: PensionHolding,
    val after: PensionHolding,
    val sharesChange: BigDecimal?,
)

/**
 * 앞선 자료와 새 자료의 차이.
 *
 * @param added 새로 편입된 종목
 * @param removed 전량 빠진 종목
 * @param topMovers 주식 수가 가장 크게 바뀐 종목(변동이 큰 순)
 */
data class PensionHoldingsDiff(
    val added: List<PensionHolding>,
    val removed: List<PensionHolding>,
    val topMovers: List<HoldingChange>,
    val totalBefore: Money?,
    val totalAfter: Money?,
) {
    companion object {
        const val TOP_MOVERS = 10
        private const val RATIO_SCALE = 6

        fun between(
            previous: PensionHoldingsSnapshot,
            next: PensionHoldingsSnapshot,
        ): PensionHoldingsDiff {
            val before = previous.holdings.associateBy { it.key }
            val after = next.holdings.associateBy { it.key }
            val movers =
                after
                    .mapNotNull { (key, holding) -> before[key]?.let { changeOf(it, holding) } }
                    .filter { it.sharesChange != null && it.sharesChange.signum() != 0 }
                    .sortedByDescending { it.sharesChange?.abs() }
                    .take(TOP_MOVERS)
            return PensionHoldingsDiff(
                added = after.filterKeys { it !in before }.values.sortedBy { it.rank },
                removed = before.filterKeys { it !in after }.values.sortedBy { it.rank },
                topMovers = movers,
                totalBefore = previous.totalValuation,
                totalAfter = next.totalValuation,
            )
        }

        private fun changeOf(before: PensionHolding, after: PensionHolding): HoldingChange {
            val from = before.shares
            val to = after.shares
            val ratio =
                if (from == null || to == null || from.signum() == 0) null
                else (to - from).divide(from, RATIO_SCALE, java.math.RoundingMode.HALF_UP)
            return HoldingChange(before, after, ratio)
        }
    }
}

/** 보유 자료에서 감지한 변화의 종류. */
enum class PensionChangeKind {
    NEW_FILING,
    AMENDED,
    NEW_DATASET,
    CONTENT_CHANGED,
}
