package banghak.stock.core.domain.market

import banghak.stock.core.domain.money.Percent
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/** 수급을 나눠 보는 투자자 분류. */
enum class InvestorGroup {
    INDIVIDUAL,
    FOREIGNER,
    INSTITUTION,
}

/**
 * 한 종목의 하루치 수급 기록.
 * 출처가 아직 주지 않은 값은 null이거나 [netBuy]에서 빠짐.
 * 수량은 주식 수이며 순매수가 음수면 순매도임.
 *
 * @property netBuy 투자자 분류별 순매수 수량
 * @property foreignHoldingRate 상장주식수 대비 외국인 보유 비율
 * @property shortSellingRate 그날 전체 거래량 대비 공매도 거래량 비율
 * @property marginBalance 신용융자 잔고 수량
 * @property marginBalanceRate 상장주식수 대비 신용융자 잔고 비율
 * @property programNetBuy 차익·비차익을 더한 프로그램 순매수 수량
 */
data class TradingTrendDay(
    val date: LocalDate,
    val netBuy: Map<InvestorGroup, BigDecimal> = emptyMap(),
    val foreignHoldingRate: Percent? = null,
    val shortSellingRate: Percent? = null,
    val marginBalance: BigDecimal? = null,
    val marginBalanceRate: Percent? = null,
    val programNetBuy: BigDecimal? = null,
) {
    /** 세 투자자 분류의 값이 모두 있으면 확정 기록임(장중 잠정 기록은 개인이 비어 있음). */
    val isConfirmed: Boolean
        get() = InvestorGroup.entries.all { it in netBuy }
}

/** 기준일이 붙은 값. */
data class Dated<T>(val date: LocalDate, val value: T)

/**
 * 한 투자자 분류의 순매수 합.
 *
 * @property latest 가장 최근 기록의 순매수. 장중에는 잠정치이며 개인은 없을 수 있음
 * @property shortWindow 확정된 최근 5거래일 합. 확정 기록이 5일에 못 미치면 null
 * @property longWindow 확정된 최근 20거래일 합. 확정 기록이 20일에 못 미치면 null
 */
data class NetBuySum(
    val investor: InvestorGroup,
    val latest: BigDecimal?,
    val shortWindow: BigDecimal?,
    val longWindow: BigDecimal?,
)

/**
 * 신용융자 잔고의 최근 값.
 *
 * @property changeOverShortWindow 5거래일 전 잔고 대비 증감률. 견줄 기록이 없거나 그 잔고가 0이면 null
 */
data class MarginLoanTrend(
    val date: LocalDate,
    val balance: BigDecimal,
    val balanceRate: Percent?,
    val changeOverShortWindow: Percent?,
)

/**
 * 수급 요약 카드에 보이는 값.
 * 항목마다 갱신 시점이 달라(신용은 다음 영업일 새벽) 기준일을 따로 가짐.
 *
 * @property latestDate 가장 최근 기록의 날짜. 기록이 없으면 null
 * @property isLatestProvisional 가장 최근 기록이 장중 잠정치면 true
 */
data class TradingTrendSummary(
    val latestDate: LocalDate?,
    val isLatestProvisional: Boolean,
    val netBuys: List<NetBuySum>,
    val foreignHolding: Dated<Percent>?,
    val shortSelling: Dated<Percent>?,
    val marginLoan: MarginLoanTrend?,
    val program: Dated<BigDecimal>?,
)

/** 화면에 주는 수급 요약과, 새로 받지 못해 저장해 둔 기록으로 만들었는지 여부. */
data class TradingTrendView(val summary: TradingTrendSummary, val isDelayed: Boolean)

/**
 * 한 종목의 일별 수급 기록 묶음.
 * 정보 표시와 토론 근거일 뿐 자동 주문의 입력이 아님.
 */
class TradingTrend(days: List<TradingTrendDay>) {
    private val days = days.sortedByDescending { it.date }
    private val confirmed = this.days.filter { it.isConfirmed }

    fun summary(): TradingTrendSummary {
        val latest = days.firstOrNull()
        return TradingTrendSummary(
            latestDate = latest?.date,
            isLatestProvisional = latest?.isConfirmed == false,
            netBuys = InvestorGroup.entries.map { netBuySumOf(it, latest) },
            foreignHolding = latestOf { it.foreignHoldingRate },
            shortSelling = latestOf { it.shortSellingRate },
            marginLoan = marginLoanTrend(),
            program = latestOf { it.programNetBuy },
        )
    }

    private fun netBuySumOf(investor: InvestorGroup, latest: TradingTrendDay?) =
        NetBuySum(
            investor,
            latest?.netBuy?.get(investor),
            windowSum(investor, SHORT_WINDOW),
            windowSum(investor, LONG_WINDOW),
        )

    // 잠정 기록은 개인이 비어 있어 분류끼리 견줄 수 없으므로 확정 기록만 더함
    private fun windowSum(investor: InvestorGroup, window: Int): BigDecimal? {
        if (confirmed.size < window) return null
        return confirmed.take(window).sumOf { it.netBuy.getValue(investor) }
    }

    private fun <T : Any> latestOf(valueOf: (TradingTrendDay) -> T?): Dated<T>? =
        days.firstNotNullOfOrNull { day ->
            valueOf(day)?.let { Dated(day.date, it) }
        }

    private fun marginLoanTrend(): MarginLoanTrend? {
        val withBalance = days.filter { it.marginBalance != null }
        val latest = withBalance.firstOrNull() ?: return null
        val balance = latest.marginBalance ?: return null
        val earlier = withBalance.getOrNull(SHORT_WINDOW)?.marginBalance
        return MarginLoanTrend(
            latest.date,
            balance,
            latest.marginBalanceRate,
            earlier?.let { changeRate(it, balance) },
        )
    }

    private fun changeRate(from: BigDecimal, to: BigDecimal): Percent? {
        if (from.signum() == 0) return null
        return Percent((to - from).divide(from, CHANGE_SCALE, RoundingMode.HALF_UP))
    }

    companion object {
        const val SHORT_WINDOW = 5
        const val LONG_WINDOW = 20

        /** 잠정 기록 하루와 휴장 직후의 빈 날을 넉넉히 덮도록 20거래일보다 조금 더 받음. */
        const val FETCH_DAYS = 25
        private const val CHANGE_SCALE = 4
    }
}
