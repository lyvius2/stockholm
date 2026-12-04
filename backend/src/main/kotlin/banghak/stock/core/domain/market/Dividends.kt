package banghak.stock.core.domain.market

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.domain.money.RoundingRules
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.NavigableMap

/**
 * 배당의 구분.
 * 국내 공시는 결산·분기·중간으로, 미국 자료는 주기(월·분기·반기·연)와 특별배당으로 나뉨.
 */
enum class DividendKind {
    YEAR_END,
    QUARTERLY,
    INTERIM,
    MONTHLY,
    SEMIANNUAL,
    ANNUAL,
    SPECIAL,
    OTHER,
}

/**
 * 1주당 배당금.
 * 주당 금액은 통화의 최소 단위보다 잘게 적히므로(0.2425달러, 362.5원) 통화 자릿수로 반올림하지 않고 그대로 둠.
 */
data class DividendAmount(val amount: BigDecimal, val currency: Currency) {
    init {
        if (amount.signum() < 0) throw InvalidValueException("배당금은 음수일 수 없습니다: $amount")
    }

    val isPositive: Boolean
        get() = amount.signum() > 0
}

/** 배당을 받는 주식의 종류. */
enum class ShareClass {
    COMMON,
    PREFERRED,
}

/**
 * 배당 결정 공시 한 건에서 읽은 내용.
 * 원문에서 배당기준일을 읽지 못한 공시는 [recordDate]가 null이며 배당 내역에 넣지 않음.
 *
 * @param payableOn 지급 예정일. 주주총회 승인이 필요한 결산배당은 공시에 적히지 않아 null임
 * @param preferredPerShare 종류주식(우선주)의 1주당 배당금. 종류주식이 없으면 null
 * @param exDate 배당락일. 국내 결정 공시에는 없어 null
 */
data class DividendDecision(
    val receiptNo: String,
    val receivedOn: LocalDate,
    val kind: DividendKind,
    val recordDate: LocalDate?,
    val payableOn: LocalDate?,
    val commonPerShare: DividendAmount?,
    val preferredPerShare: DividendAmount?,
    val exDate: LocalDate? = null,
) {
    fun perShareOf(shareClass: ShareClass): DividendAmount? =
        when (shareClass) {
            ShareClass.COMMON -> commonPerShare
            ShareClass.PREFERRED -> preferredPerShare
        }
}

/**
 * 배당 한 번.
 *
 * @param trailingYield 배당기준일까지 최근 12개월 배당 합을 그날 종가로 나눈 값. 종가를 모르면 null
 */
data class DividendPayment(
    val recordDate: LocalDate,
    val payableOn: LocalDate?,
    val perShare: DividendAmount,
    val kind: DividendKind,
    val receiptNo: String,
    val trailingYield: Percent?,
    val exDate: LocalDate? = null,
)

/** 어느 날의 최근 12개월 배당수익률. */
data class DividendYieldPoint(val day: LocalDate, val trailingYield: Percent)

/**
 * 한 종목의 배당 이력과 거기서 계산한 값.
 * 날짜의 기준은 모두 배당기준일임(국내 결산배당은 결정 공시에 지급일이 없음).
 *
 * @param payments 배당기준일이 늦은 것부터
 * @param paymentsPerYear 한 해에 배당하는 횟수(1·2·4·12). 최근 24개월에 배당이 없으면 null
 * @param recordMonths 최근 24개월 배당기준일의 달
 * @param latest 배당기준일이 지난 가장 최근 배당
 * @param averageAnnualYield 최근 다섯 해의 (그해 배당 합 ÷ 그해 마지막 종가) 평균
 * @param yieldTrend 최근 1년의 주 단위 배당수익률, 오래된 날부터
 * @param upcoming 배당기준일이 아직 오지 않았거나 지급을 기다리는 배당
 */
data class DividendHistory(
    val payments: List<DividendPayment>,
    val paymentsPerYear: Int?,
    val recordMonths: List<Int>,
    val latest: DividendPayment?,
    val averageAnnualYield: Percent?,
    val yieldTrend: List<DividendYieldPoint>,
    val upcoming: DividendPayment?,
)

/** 화면에 보일 종목의 배당 이력과 확인한 시각. */
data class StockDividends(val symbol: Symbol, val history: DividendHistory, val checkedAt: Instant)

/**
 * 배당 결정 공시들과 일별 종가로 배당 이력을 계산함.
 * 같은 배당(배당기준일과 구분이 같음)을 정정한 공시가 있으면 접수번호가 가장 늦은 것만 씀.
 * 종가는 수정주가가 아니며, 액면분할을 사이에 둔 12개월 합은 맞지 않을 수 있음.
 *
 * @param closes 거래일별 종가
 */
class DividendLedger(
    decisions: List<DividendDecision>,
    shareClass: ShareClass,
    private val closes: NavigableMap<LocalDate, BigDecimal>,
) {
    private val payouts: List<Payout> =
        decisions
            .mapNotNull { decision -> payoutOf(decision, shareClass) }
            .groupBy { it.recordDate to it.kind }
            .map { (_, sameDividend) -> sameDividend.maxBy { it.receiptNo } }
            .sortedBy { it.recordDate }

    fun historyAsOf(today: LocalDate): DividendHistory {
        val payments = payouts.map(::paymentOf).sortedByDescending { it.recordDate }
        val recent = payouts.filter {
            it.recordDate.isIn(today.minusYears(SCHEDULE_YEARS.toLong()), today)
        }
        return DividendHistory(
            payments = payments,
            paymentsPerYear = paymentsPerYearOf(recent.size),
            recordMonths = recent.map { it.recordDate.monthValue }.distinct().sorted(),
            latest = payments.firstOrNull { !it.recordDate.isAfter(today) },
            averageAnnualYield = averageAnnualYieldAsOf(today),
            yieldTrend = yieldTrendAsOf(today),
            upcoming = payments.lastOrNull { isAwaited(it, today) },
        )
    }

    private fun paymentOf(payout: Payout) =
        DividendPayment(
            recordDate = payout.recordDate,
            payableOn = payout.payableOn,
            perShare = payout.perShare,
            kind = payout.kind,
            receiptNo = payout.receiptNo,
            trailingYield = trailingYieldOn(payout.recordDate),
            exDate = payout.exDate,
        )

    // 최근 24개월의 배당 횟수를 한 해 횟수로 바꿔 가장 가까운 주기(연·반기·분기·월)에 맞춤.
    // 특별배당이 한 번 섞여도 주기가 바뀌지 않게 하기 위함
    private fun paymentsPerYearOf(recentCount: Int): Int? {
        if (recentCount == 0) return null
        return FREQUENCIES.minBy { kotlin.math.abs(it * SCHEDULE_YEARS - recentCount) }
    }

    private fun averageAnnualYieldAsOf(today: LocalDate): Percent? {
        val firstYear = payouts.firstOrNull()?.recordDate?.year ?: return null
        val lastYear = lastSettledYearAsOf(today)
        val yields =
            (maxOf(firstYear, lastYear - AVERAGE_YEARS + 1)..lastYear).mapNotNull { year ->
                val close = closeOn(LocalDate.of(year, 12, 31)) ?: return@mapNotNull null
                val paid =
                    payouts.filter { it.recordDate.year == year }.sumOf { it.perShare.amount }
                ratioOf(paid, close)
            }
        if (yields.isEmpty()) return null
        return Percent(
            yields
                .reduce(BigDecimal::add)
                .divide(BigDecimal(yields.size), RoundingRules.RATIO_SCALE, RoundingRules.MONEY)
        )
    }

    // 결산배당은 이듬해 2~3월에야 공시되므로, 3월이 지나기 전에는 지난해를 아직 다 모이지 않은 해로 봄
    private fun lastSettledYearAsOf(today: LocalDate): Int =
        if (today.monthValue > YEAR_END_NOTICE_MONTH) today.year - 1 else today.year - 2

    private fun yieldTrendAsOf(today: LocalDate): List<DividendYieldPoint> =
        (TREND_WEEKS downTo 0L).mapNotNull { weeksAgo ->
            val day = today.minusWeeks(weeksAgo)
            trailingYieldOn(day)?.let { DividendYieldPoint(day, it) }
        }

    // 배당기준일이 아직 오지 않았거나 지급 예정일이 남은 배당.
    // 지급 예정일이 공시에 없는 결산배당은 주주총회 뒤 한 달 안에 지급하므로 배당기준일부터 넉 달 동안 기다리는 것으로 봄
    private fun isAwaited(payment: DividendPayment, today: LocalDate): Boolean {
        if (payment.recordDate.isAfter(today)) return true
        val payableBy = payment.payableOn ?: payment.recordDate.plusMonths(UNPAID_MONTHS)
        return !payableBy.isBefore(today)
    }

    private fun trailingYieldOn(day: LocalDate): Percent? {
        val close = closeOn(day) ?: return null
        val paid =
            payouts
                .filter { it.recordDate.isIn(day.minusYears(1), day) }
                .sumOf { it.perShare.amount }
        return Percent(ratioOf(paid, close))
    }

    private fun ratioOf(paid: BigDecimal, close: BigDecimal): BigDecimal =
        paid.divide(close, RoundingRules.RATIO_SCALE, RoundingRules.MONEY)

    // 그날이 휴장이면 직전 거래일의 종가를 씀.
    // 일봉이 열흘 넘게 비어 있으면 모르는 것으로 봄
    private fun closeOn(day: LocalDate): BigDecimal? =
        closes
            .floorEntry(day)
            ?.takeIf { it.key.isAfter(day.minusDays(STALE_CLOSE_DAYS)) && it.value.signum() > 0 }
            ?.value

    // 정확히 12개월 전의 배당은 넣지 않음(시작일 제외, 끝일 포함)
    private fun LocalDate.isIn(startExclusive: LocalDate, endInclusive: LocalDate): Boolean =
        isAfter(startExclusive) && !isAfter(endInclusive)

    private fun payoutOf(decision: DividendDecision, shareClass: ShareClass): Payout? {
        val recordDate = decision.recordDate ?: return null
        val perShare = decision.perShareOf(shareClass)?.takeIf { it.isPositive } ?: return null
        return Payout(
            recordDate,
            decision.payableOn,
            perShare,
            decision.kind,
            decision.receiptNo,
            decision.exDate,
        )
    }

    private class Payout(
        val recordDate: LocalDate,
        val payableOn: LocalDate?,
        val perShare: DividendAmount,
        val kind: DividendKind,
        val receiptNo: String,
        val exDate: LocalDate?,
    )

    companion object {
        private const val SCHEDULE_YEARS = 2
        private const val AVERAGE_YEARS = 5
        private const val TREND_WEEKS = 52L
        private const val UNPAID_MONTHS = 4L
        private const val STALE_CLOSE_DAYS = 10L
        private const val YEAR_END_NOTICE_MONTH = 3
        private val FREQUENCIES = listOf(1, 2, 4, 12)
    }
}
