package banghak.stock.core.domain.portfolio

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.domain.trading.OrderListing
import banghak.stock.core.domain.trading.OrderSide
import banghak.stock.core.domain.trading.Quantity
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

/** 거래내역 패널(F20)의 묶음 단위. */
enum class PeriodUnit {
    DAY,
    MONTH,
    QUARTER,
    CUSTOM,
}

/**
 * 조회 구간.
 * [toExclusive]는 포함하지 않음.
 */
data class HistoryRange(val from: Instant, val toExclusive: Instant) {
    init {
        if (!from.isBefore(toExclusive)) throw InvalidValueException("구간의 끝은 시작보다 늦어야 합니다")
    }

    fun contains(at: Instant): Boolean = !at.isBefore(from) && at.isBefore(toExclusive)
}

/**
 * 조회 날짜 구간(끝 날짜 포함).
 * 같은 날짜라도 국내는 한국 시간, 미국은 미국 동부시간으로 해석해 시장마다 다른 순간 구간이 됨.
 */
data class HistoryDates(val fromDate: LocalDate, val toDate: LocalDate) {
    init {
        if (fromDate.isAfter(toDate)) throw InvalidValueException("시작일이 종료일보다 늦습니다")
    }

    fun rangeFor(market: Market): HistoryRange =
        HistoryRange(
            fromDate.atStartOfDay(market.zone).toInstant(),
            toDate.plusDays(1).atStartOfDay(market.zone).toInstant(),
        )
}

/**
 * 매도 체결이 lot 하나를 소진한 기록의 읽기 모델(`lot_disposal` 한 행).
 * 실현손익의 원천은 이 행들이며 토스 값은 쓰지 않음.
 * [realizedKrw]와 [fxPnlKrw]는 매도 시점 환율을 받지 못했으면 null임.
 */
data class RealizedTrade(
    /**
     * `lot_disposal` 행의 id.
     * 한 매도가 여러 lot을 소진하면 주문·종목·시각이 같으므로 이 값만 유일함.
     */
    val disposalId: String,
    val symbol: Symbol,
    val brokerOrderId: String,
    val quantity: Quantity,
    val sellPrice: Money,
    val buyUnitCost: Money,
    val fee: Money,
    val tax: Money,
    val realized: Money,
    val realizedKrw: Money?,
    val fxPnlKrw: Money?,
    val holdingDays: Long,
    val lotOrigin: BuyOrigin,
    val disposedAt: Instant,
) {
    /**
     * 매매손익(원화) = 원화 실현손익 − 환차손익.
     * 둘의 합이 항상 원화 실현손익과 같음.
     */
    val tradePnlKrw: Money?
        get() = realizedKrw?.let { krw -> fxPnlKrw?.let(krw::minus) }

    val buyAmount: Money
        get() = buyUnitCost.times(quantity)

    val sellAmount: Money
        get() = sellPrice.times(quantity)

    val costs: Money
        get() = fee.plus(tax)

    /**
     * 매입원가 대비 실현손익.
     * 매입원가가 0이면 null임.
     */
    val returnRate: Percent?
        get() = if (buyAmount.amount.signum() == 0) null else realized.ratioTo(buyAmount)
}

/**
 * 묶음 하나를 가리키는 키.
 * 국내는 한국 시간, 미국은 미국 동부시간 날짜로 정함.
 */
data class PeriodKey(val start: LocalDate, val label: String)

object PeriodGrouping {
    /**
     * [at]이 [market]의 날짜 기준으로 어느 묶음에 드는지.
     * 직접 지정은 구간 전체가 한 묶음임.
     */
    fun keyOf(at: Instant, market: Market, unit: PeriodUnit, dates: HistoryDates): PeriodKey {
        val date = at.atZone(market.zone).toLocalDate()
        return when (unit) {
            PeriodUnit.DAY ->
                PeriodKey(date, "%d.%02d.%02d".format(date.year, date.monthValue, date.dayOfMonth))
            PeriodUnit.MONTH ->
                PeriodKey(date.withDayOfMonth(1), "%d.%02d".format(date.year, date.monthValue))
            PeriodUnit.QUARTER -> {
                val quarter = (date.monthValue - 1) / 3 + 1
                PeriodKey(
                    date.withMonth((quarter - 1) * 3 + 1).withDayOfMonth(1),
                    "${date.year} Q$quarter",
                )
            }
            PeriodUnit.CUSTOM ->
                PeriodKey(dates.fromDate, "${labelOf(dates.fromDate)} ~ ${labelOf(dates.toDate)}")
        }
    }

    private fun labelOf(date: LocalDate) =
        "%d.%02d.%02d".format(date.year, date.monthValue, date.dayOfMonth)
}

/**
 * 통화별 합계.
 * 국내(원)와 미국(달러)을 섞지 않음.
 */
data class MoneyTotals(val byCurrency: Map<Currency, Money>) {
    fun plus(money: Money): MoneyTotals {
        val current = byCurrency[money.currency] ?: Money.zero(money.currency)
        return MoneyTotals(byCurrency + (money.currency to current.plus(money)))
    }

    fun of(currency: Currency): Money = byCurrency[currency] ?: Money.zero(currency)

    companion object {
        val EMPTY = MoneyTotals(emptyMap())

        fun sumOf(moneys: List<Money>): MoneyTotals = moneys.fold(EMPTY) { acc, m -> acc.plus(m) }
    }
}

/**
 * 손익 탭의 요약(기간 전체 또는 묶음 하나).
 * 원화 합계는 환율을 모르는 거래가 하나라도 있으면 null("—").
 * [returnRate]는 매입원가 통화가 하나일 때만 계산함(섞이면 null).
 */
data class RealizedSummary(
    val realized: MoneyTotals,
    val realizedKrw: Money?,
    val tradePnlKrw: Money?,
    val fxPnlKrw: Money?,
    val buyAmount: MoneyTotals,
    val sellAmount: MoneyTotals,
    val costs: MoneyTotals,
    val returnRate: Percent?,
    val count: Int,
) {
    companion object {
        fun of(trades: List<RealizedTrade>): RealizedSummary {
            val buyAmount = MoneyTotals.sumOf(trades.map { it.buyAmount })
            val realized = MoneyTotals.sumOf(trades.map { it.realized })
            val single = buyAmount.byCurrency.keys.singleOrNull()
            val base = single?.let(buyAmount::of)
            return RealizedSummary(
                realized = realized,
                realizedKrw = sumKrw(trades.map { it.realizedKrw }),
                tradePnlKrw = sumKrw(trades.map { it.tradePnlKrw }),
                fxPnlKrw = sumKrw(trades.map { it.fxPnlKrw }),
                buyAmount = buyAmount,
                sellAmount = MoneyTotals.sumOf(trades.map { it.sellAmount }),
                costs = MoneyTotals.sumOf(trades.map { it.costs }),
                returnRate =
                    if (base == null || base.amount.signum() == 0) null
                    else realized.of(single).ratioTo(base),
                count = trades.size,
            )
        }

        private fun sumKrw(values: List<Money?>): Money? {
            if (values.any { it == null }) return null
            return values.filterNotNull().fold(Money.zero(Currency.KRW)) { acc, m -> acc.plus(m) }
        }
    }
}

data class RealizedGroup(
    val key: PeriodKey,
    val summary: RealizedSummary,
    val trades: List<RealizedTrade>,
)

/** 손익 탭 응답: 기간 요약 + 묶음(최신순, 묶음 안도 최신순). */
data class RealizedHistory(val summary: RealizedSummary, val groups: List<RealizedGroup>) {
    companion object {
        fun build(
            trades: List<RealizedTrade>,
            unit: PeriodUnit,
            dates: HistoryDates,
        ): RealizedHistory {
            val groups =
                trades
                    .groupBy { PeriodGrouping.keyOf(it.disposedAt, it.symbol.market, unit, dates) }
                    .map { (key, members) ->
                        val sorted = members.sortedByDescending { it.disposedAt }
                        RealizedGroup(key, RealizedSummary.of(sorted), sorted)
                    }
                    .sortedWith(
                        compareByDescending<RealizedGroup> { it.key.start }.thenBy { it.key.label }
                    )
            return RealizedHistory(RealizedSummary.of(trades), groups)
        }
    }
}

/** 매매내역 탭의 묶음으로, 체결된 주문을 lot 매칭 없이 그대로 담고 매수·매도 합계를 함께 담음. */
data class TradeGroup(
    val key: PeriodKey,
    val buyAmount: MoneyTotals,
    val sellAmount: MoneyTotals,
    val count: Int,
    val orders: List<OrderListing>,
) {
    companion object {
        /**
         * 체결 수량이 있는 주문만 넣음(미체결·취소·거부 제외, 부분 체결은 열려 있어도 포함).
         * 묶음 시각은 증권사 종료 시각이고, 아직 열린 부분 체결은 마지막 기록 시각(건별 체결 시각은 토스가 주지 않음).
         */
        fun build(
            orders: List<OrderListing>,
            unit: PeriodUnit,
            dates: HistoryDates,
        ): List<TradeGroup> =
            orders
                .filter { !it.filledQuantity.isZero && it.filledAmount != null }
                .groupBy {
                    PeriodGrouping.keyOf(it.closedOrUpdatedAt, it.symbol.market, unit, dates)
                }
                .map { (key, members) ->
                    val sorted = members.sortedByDescending { it.closedOrUpdatedAt }
                    TradeGroup(
                        key = key,
                        buyAmount =
                            MoneyTotals.sumOf(
                                sorted
                                    .filter { it.side == OrderSide.BUY }
                                    .mapNotNull { it.filledAmount }
                            ),
                        sellAmount =
                            MoneyTotals.sumOf(
                                sorted
                                    .filter { it.side == OrderSide.SELL }
                                    .mapNotNull { it.filledAmount }
                            ),
                        count = sorted.size,
                        orders = sorted,
                    )
                }
                .sortedWith(
                    compareByDescending<TradeGroup> { it.key.start }.thenBy { it.key.label }
                )
    }
}

/**
 * 해외주식 양도세 안내(정보 표시이지 세금 계산 서비스가 아님).
 * 대상 금액 = 그 해 미국 종목 양도차익(원화 실현손익 합) − 기본공제, 0 미만이면 0.
 * 예상 부과액 = 대상 금액 × 22%(양도소득세 20% + 지방소득세 2%).
 * 환율은 결제일 기준환율이 원칙이나 체결 시각 환율로 근사함.
 */
data class CapitalGainsEstimate(
    val year: Int,
    val gainKrw: Money?,
    val taxableKrw: Money?,
    val estimatedTaxKrw: Money?,
) {
    companion object {
        val BASIC_DEDUCTION_KRW: Money = Money.of(2_500_000L, Currency.KRW)
        val TAX_RATE: BigDecimal = BigDecimal("0.22")

        fun of(year: Int, usTradesInYear: List<RealizedTrade>): CapitalGainsEstimate {
            if (usTradesInYear.any { it.realizedKrw == null })
                return CapitalGainsEstimate(year, null, null, null)
            val gain =
                usTradesInYear
                    .mapNotNull { it.realizedKrw }
                    .fold(Money.zero(Currency.KRW)) { acc, m -> acc.plus(m) }
            val taxable =
                if (gain.minus(BASIC_DEDUCTION_KRW).amount.signum() > 0)
                    gain.minus(BASIC_DEDUCTION_KRW)
                else Money.zero(Currency.KRW)
            return CapitalGainsEstimate(year, gain, taxable, taxable.times(TAX_RATE))
        }
    }
}
