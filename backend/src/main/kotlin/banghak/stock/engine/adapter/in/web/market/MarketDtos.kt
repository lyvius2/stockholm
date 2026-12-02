package banghak.stock.engine.adapter.`in`.web.market

import banghak.stock.core.domain.market.Mover
import banghak.stock.core.domain.market.MoverBoard
import banghak.stock.core.domain.market.RankChange
import banghak.stock.core.domain.market.StockFlags
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.trading.Chart
import banghak.stock.core.domain.trading.ChartBar
import banghak.stock.core.domain.trading.ChartResolution
import banghak.stock.core.domain.trading.DaySummary
import banghak.stock.core.domain.trading.OrderBook
import banghak.stock.core.domain.trading.PriceChange
import banghak.stock.core.domain.trading.Quote
import banghak.stock.engine.adapter.`in`.web.common.MoneyDto
import banghak.stock.engine.adapter.`in`.web.common.SymbolDto
import banghak.stock.engine.adapter.`in`.web.common.toPlainString
import banghak.stock.engine.adapter.`in`.ws.LevelDto
import banghak.stock.engine.adapter.`in`.ws.PriceChangeDto
import com.fasterxml.jackson.annotation.JsonProperty
import java.time.Instant

/**
 * 차트 응답.
 * 봉은 시각 오름차순이고 평균은 봉과 같은 길이의 배열(앞쪽 모자란 구간은 null).
 */
/**
 * 현재가 단건.
 * 스트림의 quote와 같은 값에 종목을 붙임.
 */
data class QuoteResponse(
    val symbol: SymbolDto,
    val last: MoneyDto,
    val asOf: Instant,
    val change: PriceChangeDto?,
) {
    companion object {
        fun of(quote: Quote, change: PriceChange?) =
            QuoteResponse(
                SymbolDto.of(quote.symbol),
                MoneyDto.of(quote.last),
                quote.asOf,
                change?.let(PriceChangeDto::of),
            )
    }
}

/**
 * 가장 최근 거래일의 요약.
 * 등락은 그 거래일 종가의 전 거래일 대비이며, 장중의 등락은 실시간 현재가에 실려 옴.
 */
data class DaySummaryResponse(
    val symbol: SymbolDto,
    val tradingDay: String,
    val open: MoneyDto,
    val high: MoneyDto,
    val low: MoneyDto,
    val close: MoneyDto,
    val volume: String,
    val previousClose: MoneyDto?,
    val change: PriceChangeDto?,
    @get:JsonProperty("isDelayed") val isDelayed: Boolean,
) {
    companion object {
        fun of(summary: DaySummary) =
            DaySummaryResponse(
                symbol = SymbolDto.of(summary.symbol),
                tradingDay = summary.tradingDay.toString(),
                open = MoneyDto.of(summary.open),
                high = MoneyDto.of(summary.high),
                low = MoneyDto.of(summary.low),
                close = MoneyDto.of(summary.close),
                volume = summary.volume.toString(),
                previousClose = summary.previousClose?.let(MoneyDto::of),
                change = summary.change?.let(PriceChangeDto::of),
                isDelayed = summary.isDelayed,
            )
    }
}

/**
 * 호가 단건.
 * 매도는 낮은 가격부터, 매수는 높은 가격부터.
 */
data class OrderBookResponse(
    val symbol: SymbolDto,
    val asks: List<LevelDto>,
    val bids: List<LevelDto>,
    val asOf: Instant,
) {
    companion object {
        fun of(book: OrderBook) =
            OrderBookResponse(
                SymbolDto.of(book.symbol),
                book.asks.map { LevelDto(MoneyDto.of(it.price), it.quantity.toString()) },
                book.bids.map { LevelDto(MoneyDto.of(it.price), it.quantity.toString()) },
                book.asOf,
            )
    }
}

data class ChartResponse(
    val symbol: SymbolDto,
    val resolution: String,
    val bars: List<ChartBarDto>,
    val closeAverages: Map<String, List<MoneyDto?>>,
    val volumeAverage: List<String?>,
    val nextBefore: Instant?,
    @get:JsonProperty("isDelayed") val isDelayed: Boolean,
) {
    companion object {
        fun of(symbol: Symbol, resolution: ChartResolution, chart: Chart) =
            ChartResponse(
                symbol = SymbolDto.of(symbol),
                resolution = resolution.name,
                bars = chart.bars.map(ChartBarDto::of),
                closeAverages =
                    chart.closeAverages
                        .mapKeys { (window, _) -> window.toString() }
                        .mapValues { (_, averages) -> averages.map { it?.let(MoneyDto::of) } },
                volumeAverage = chart.volumeAverage.map { it?.toPlainString() },
                nextBefore = chart.nextBefore,
                isDelayed = chart.isDelayed,
            )
    }
}

data class ChartBarDto(
    val openTime: Instant,
    val open: MoneyDto,
    val high: MoneyDto,
    val low: MoneyDto,
    val close: MoneyDto,
    val volume: String,
) {
    companion object {
        fun of(bar: ChartBar) =
            ChartBarDto(
                bar.openTime,
                MoneyDto.of(bar.open),
                MoneyDto.of(bar.high),
                MoneyDto.of(bar.low),
                MoneyDto.of(bar.close),
                bar.volume.toString(),
            )
    }
}

/**
 * 급등락 판.
 * 급등·급락 각 5개까지.
 */
data class MoverBoardResponse(
    val market: String,
    val gainers: List<MoverDto>,
    val losers: List<MoverDto>,
    val session: String,
    val asOf: Instant,
    @get:JsonProperty("isDelayed") val isDelayed: Boolean,
) {
    companion object {
        fun of(board: MoverBoard) =
            MoverBoardResponse(
                board.market.name,
                board.gainers.map(MoverDto::of),
                board.losers.map(MoverDto::of),
                board.session.name,
                board.asOf,
                board.isDelayed,
            )
    }
}

data class MoverDto(
    val rank: Int,
    val symbol: SymbolDto,
    val last: MoneyDto,
    val changeRate: String?,
    val tradingVolume: String,
    val rankChange: RankChangeDto,
    val flags: StockFlagsDto?,
) {
    companion object {
        fun of(mover: Mover) =
            MoverDto(
                mover.rank,
                SymbolDto.of(mover.symbol),
                MoneyDto.of(mover.last),
                mover.changeRate?.toPlainString(),
                mover.tradingVolume.toPlainString(),
                RankChangeDto.of(mover.rankChange),
                mover.flags?.let(StockFlagsDto::of),
            )
    }
}

/**
 * 직전 판 대비 순위 변동.
 * places는 UP·DOWN에만 있음.
 */
data class RankChangeDto(val kind: String, val places: Int?) {
    companion object {
        fun of(change: RankChange) =
            when (change) {
                RankChange.New -> RankChangeDto("NEW", null)
                RankChange.Same -> RankChangeDto("SAME", null)
                is RankChange.Up -> RankChangeDto("UP", change.places)
                is RankChange.Down -> RankChangeDto("DOWN", change.places)
            }
    }
}

/**
 * 종목 경고 플래그.
 * 거래정지·관리종목은 출처가 없으면 null(모름).
 */
data class StockFlagsDto(
    @get:JsonProperty("isInvestmentWarning") val isInvestmentWarning: Boolean,
    @get:JsonProperty("isInvestmentRisk") val isInvestmentRisk: Boolean,
    @get:JsonProperty("isOverheated") val isOverheated: Boolean,
    @get:JsonProperty("isLiquidationTrading") val isLiquidationTrading: Boolean,
    @get:JsonProperty("isViStatic") val isViStatic: Boolean,
    @get:JsonProperty("isViDynamic") val isViDynamic: Boolean,
    @get:JsonProperty("hasUnknownWarning") val hasUnknownWarning: Boolean,
    @get:JsonProperty("isTradingHalted") val isTradingHalted: Boolean?,
    @get:JsonProperty("isAdministrative") val isAdministrative: Boolean?,
    val asOf: Instant,
) {
    companion object {
        fun of(flags: StockFlags) =
            StockFlagsDto(
                isInvestmentWarning = flags.isInvestmentWarning,
                isInvestmentRisk = flags.isInvestmentRisk,
                isOverheated = flags.isOverheated,
                isLiquidationTrading = flags.isLiquidationTrading,
                isViStatic = flags.isViStatic,
                isViDynamic = flags.isViDynamic,
                hasUnknownWarning = flags.hasUnknownWarning,
                isTradingHalted = flags.isTradingHalted,
                isAdministrative = flags.isAdministrative,
                asOf = flags.asOf,
            )
    }
}
