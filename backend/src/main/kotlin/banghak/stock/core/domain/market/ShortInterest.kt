package banghak.stock.core.domain.market

import banghak.stock.core.domain.money.Percent
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/**
 * 미국 종목의 공매도 잔고 보고 한 건(FINRA 집계, 한 달에 두 번).
 *
 * @property settlementDate 잔고를 센 결제일
 * @property shares 공매도 잔고 주식 수
 * @property averageDailyVolume 그 기간의 하루 평균 거래량
 * @property daysToCover 평균 거래량으로 잔고를 모두 되사는 데 걸리는 날 수
 */
data class ShortInterestReport(
    val settlementDate: LocalDate,
    val shares: BigDecimal,
    val averageDailyVolume: BigDecimal? = null,
    val daysToCover: BigDecimal? = null,
)

/** 시장에서 거래될 수 있는 유동 주식 수와 그 기준일. */
data class FreeFloat(val effectiveDate: LocalDate, val shares: BigDecimal)

/**
 * 수급 심리 카드에 보이는 공매도 잔고 요약.
 *
 * @property latest 가장 최근 보고. 보고가 없는 종목이면 null
 * @property previousDate 견준 직전 보고의 결제일
 * @property changeFromPrevious 직전 보고 대비 잔고 증감률. 직전 보고가 없거나 그 잔고가 0이면 null
 * @property floatRatio 유동 주식 대비 공매도 잔고 비율. 유동 주식을 모르거나 0이면 null
 * @property floatDate 유동 주식 수의 기준일
 */
data class ShortInterestSummary(
    val latest: ShortInterestReport?,
    val previousDate: LocalDate?,
    val changeFromPrevious: Percent?,
    val floatRatio: Percent?,
    val floatDate: LocalDate?,
) {
    companion object {
        private const val RATIO_SCALE = 4

        /** [reports]는 순서와 상관없이 받아 결제일이 늦은 두 건을 씀. */
        fun of(reports: List<ShortInterestReport>, freeFloat: FreeFloat?): ShortInterestSummary {
            val newest = reports.sortedByDescending { it.settlementDate }
            val latest = newest.firstOrNull()
            val previous = newest.getOrNull(1)
            val change = previous?.let { ratio(latest?.shares?.minus(it.shares), it.shares) }
            val floatRatio = freeFloat?.let { ratio(latest?.shares, it.shares) }
            return ShortInterestSummary(
                latest,
                previous?.settlementDate.takeIf { change != null },
                change,
                floatRatio,
                freeFloat?.effectiveDate.takeIf { floatRatio != null },
            )
        }

        private fun ratio(numerator: BigDecimal?, denominator: BigDecimal): Percent? {
            if (numerator == null || denominator.signum() == 0) return null
            return Percent(numerator.divide(denominator, RATIO_SCALE, RoundingMode.HALF_UP))
        }
    }
}

/** 화면에 주는 공매도 잔고 요약과, 새로 받지 못해 전에 받은 값으로 답했는지 여부. */
data class ShortInterestView(val summary: ShortInterestSummary, val isDelayed: Boolean)
