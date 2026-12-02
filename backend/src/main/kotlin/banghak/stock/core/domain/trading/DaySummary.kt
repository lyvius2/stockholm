package banghak.stock.core.domain.trading

import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.money.Percent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 기준 종가 대비 등락.
 *
 * @param rate 등락률. 기준 종가가 0이면 null
 */
data class PriceChange(val amount: Money, val rate: Percent?)

/**
 * 가장 최근 거래일의 시가·고가·저가·종가·거래량과 그 전 거래일의 종가.
 * 토스 현재가에는 전일 종가와 거래량이 없어 일봉에서 구함.
 *
 * @param tradingDay 가장 최근 일봉의 거래일
 * @param previousClose 그 전 거래일의 종가. 일봉이 하나뿐이면(신규 상장) null
 * @param isDelayed 증권사에서 새로 받지 못해 저장된 일봉으로 답했으면 true
 */
data class DaySummary(
    val symbol: Symbol,
    val tradingDay: LocalDate,
    val open: Money,
    val high: Money,
    val low: Money,
    val close: Money,
    val volume: Quantity,
    val previousClose: Money?,
    val isDelayed: Boolean,
) {
    /** 가장 최근 거래일 종가의 전 거래일 대비 등락. */
    val change: PriceChange?
        get() = previousClose?.let { changeFrom(it, close) }

    /**
     * [at]에 체결된 [price]의 등락.
     * 체결이 가장 최근 일봉의 거래일보다 뒤의 날이면(오늘 일봉이 아직 없는 장 초반) 그 일봉의 종가가 기준이고, 같은 날이면 그 전 거래일의 종가가 기준임.
     * 통화가 다르거나 기준이 없으면 null.
     */
    fun changeOf(price: Money, at: Instant): PriceChange? {
        val isNextDay = at.atZone(symbol.market.zone).toLocalDate().isAfter(tradingDay)
        val base = if (isNextDay) close else previousClose
        if (base == null || base.currency != price.currency) return null
        return changeFrom(base, price)
    }

    companion object {
        // 토스 일봉의 시작 시각은 그 거래일 0시(한국 시간)이므로 미국 종목도 거래일은 한국 날짜로 읽음
        private val CANDLE_DAY_ZONE: ZoneId = ZoneId.of("Asia/Seoul")

        /**
         * 최신순 일봉에서 요약을 만듦.
         * 일봉이 하나도 없으면 null.
         */
        fun of(symbol: Symbol, newestFirst: List<Candle>, isDelayed: Boolean): DaySummary? {
            val latest = newestFirst.firstOrNull() ?: return null
            return DaySummary(
                symbol = symbol,
                tradingDay = latest.openTime.atZone(CANDLE_DAY_ZONE).toLocalDate(),
                open = latest.open,
                high = latest.high,
                low = latest.low,
                close = latest.close,
                volume = latest.volume,
                previousClose = newestFirst.getOrNull(1)?.close,
                isDelayed = isDelayed,
            )
        }

        private fun changeFrom(base: Money, price: Money): PriceChange {
            val amount = price.minus(base)
            return PriceChange(amount, if (base.isZero) null else amount.ratioTo(base))
        }
    }
}
