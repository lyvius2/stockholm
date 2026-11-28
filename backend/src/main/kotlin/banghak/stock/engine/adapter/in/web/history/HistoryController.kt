package banghak.stock.engine.adapter.`in`.web.history

import banghak.stock.core.domain.account.Principal
import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.portfolio.CapitalGainsEstimate
import banghak.stock.core.domain.portfolio.HistoryDates
import banghak.stock.core.domain.portfolio.MoneyTotals
import banghak.stock.core.domain.portfolio.PeriodKey
import banghak.stock.core.domain.portfolio.PeriodUnit
import banghak.stock.core.domain.portfolio.RealizedGroup
import banghak.stock.core.domain.portfolio.RealizedHistory
import banghak.stock.core.domain.portfolio.RealizedSummary
import banghak.stock.core.domain.portfolio.RealizedTrade
import banghak.stock.core.domain.portfolio.TradeGroup
import banghak.stock.core.usecase.HistoryQuery
import banghak.stock.core.usecase.LookupTradeHistoryUseCase
import banghak.stock.engine.adapter.`in`.web.common.MoneyDto
import banghak.stock.engine.adapter.`in`.web.common.SymbolDto
import banghak.stock.engine.adapter.`in`.web.common.enumOf
import banghak.stock.engine.adapter.`in`.web.order.OrderListingResponse
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Instant
import java.time.LocalDate
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** 통화별 합계는 통화 코드를 키로 삼음. */
typealias MoneyTotalsDto = Map<String, MoneyDto>

fun MoneyTotals.toDto(): MoneyTotalsDto =
    byCurrency.entries.associate { (currency, money) -> currency.name to MoneyDto.of(money) }

data class PeriodKeyDto(val start: String, val label: String) {
    companion object {
        fun of(key: PeriodKey) = PeriodKeyDto(key.start.toString(), key.label)
    }
}

data class RealizedSummaryDto(
    val realized: MoneyTotalsDto,
    val realizedKrw: MoneyDto?,
    val tradePnlKrw: MoneyDto?,
    val fxPnlKrw: MoneyDto?,
    val buyAmount: MoneyTotalsDto,
    val sellAmount: MoneyTotalsDto,
    val costs: MoneyTotalsDto,
    val returnRate: String?,
    val count: Int,
) {
    companion object {
        fun of(summary: RealizedSummary) =
            RealizedSummaryDto(
                realized = summary.realized.toDto(),
                realizedKrw = summary.realizedKrw?.let(MoneyDto::of),
                tradePnlKrw = summary.tradePnlKrw?.let(MoneyDto::of),
                fxPnlKrw = summary.fxPnlKrw?.let(MoneyDto::of),
                buyAmount = summary.buyAmount.toDto(),
                sellAmount = summary.sellAmount.toDto(),
                costs = summary.costs.toDto(),
                returnRate = summary.returnRate?.ratio?.toPlainString(),
                count = summary.count,
            )
    }
}

data class RealizedTradeDto(
    val disposalId: String,
    val symbol: SymbolDto,
    val brokerOrderId: String,
    val quantity: String,
    val sellPrice: MoneyDto,
    val buyUnitCost: MoneyDto,
    val fee: MoneyDto,
    val tax: MoneyDto,
    val realized: MoneyDto,
    val realizedKrw: MoneyDto?,
    val tradePnlKrw: MoneyDto?,
    val fxPnlKrw: MoneyDto?,
    val returnRate: String?,
    val holdingDays: Long,
    val lotOrigin: String,
    val disposedAt: Instant,
) {
    companion object {
        fun of(trade: RealizedTrade) =
            RealizedTradeDto(
                disposalId = trade.disposalId,
                symbol = SymbolDto.of(trade.symbol),
                brokerOrderId = trade.brokerOrderId,
                quantity = trade.quantity.toString(),
                sellPrice = MoneyDto.of(trade.sellPrice),
                buyUnitCost = MoneyDto.of(trade.buyUnitCost),
                fee = MoneyDto.of(trade.fee),
                tax = MoneyDto.of(trade.tax),
                realized = MoneyDto.of(trade.realized),
                realizedKrw = trade.realizedKrw?.let(MoneyDto::of),
                tradePnlKrw = trade.tradePnlKrw?.let(MoneyDto::of),
                fxPnlKrw = trade.fxPnlKrw?.let(MoneyDto::of),
                returnRate = trade.returnRate?.ratio?.toPlainString(),
                holdingDays = trade.holdingDays,
                lotOrigin = trade.lotOrigin.name,
                disposedAt = trade.disposedAt,
            )
    }
}

data class RealizedGroupDto(
    val key: PeriodKeyDto,
    val summary: RealizedSummaryDto,
    val trades: List<RealizedTradeDto>,
) {
    companion object {
        fun of(group: RealizedGroup) =
            RealizedGroupDto(
                PeriodKeyDto.of(group.key),
                RealizedSummaryDto.of(group.summary),
                group.trades.map(RealizedTradeDto::of),
            )
    }
}

data class RealizedHistoryResponse(
    val summary: RealizedSummaryDto,
    val groups: List<RealizedGroupDto>,
) {
    companion object {
        fun of(history: RealizedHistory) =
            RealizedHistoryResponse(
                RealizedSummaryDto.of(history.summary),
                history.groups.map(RealizedGroupDto::of),
            )
    }
}

data class TradeGroupDto(
    val key: PeriodKeyDto,
    val buyAmount: MoneyTotalsDto,
    val sellAmount: MoneyTotalsDto,
    val count: Int,
    val orders: List<OrderListingResponse>,
) {
    companion object {
        fun of(group: TradeGroup) =
            TradeGroupDto(
                PeriodKeyDto.of(group.key),
                group.buyAmount.toDto(),
                group.sellAmount.toDto(),
                group.count,
                group.orders.map(OrderListingResponse::of),
            )
    }
}

data class TradeHistoryResponse(val groups: List<TradeGroupDto>)

data class CapitalGainsResponse(
    val year: Int,
    val gainKrw: MoneyDto?,
    val taxableKrw: MoneyDto?,
    val estimatedTaxKrw: MoneyDto?,
    val basicDeductionKrw: MoneyDto,
    val taxRate: String,
) {
    companion object {
        fun of(estimate: CapitalGainsEstimate) =
            CapitalGainsResponse(
                year = estimate.year,
                gainKrw = estimate.gainKrw?.let(MoneyDto::of),
                taxableKrw = estimate.taxableKrw?.let(MoneyDto::of),
                estimatedTaxKrw = estimate.estimatedTaxKrw?.let(MoneyDto::of),
                basicDeductionKrw = MoneyDto.of(CapitalGainsEstimate.BASIC_DEDUCTION_KRW),
                taxRate = CapitalGainsEstimate.TAX_RATE.toPlainString(),
            )
    }
}

/**
 * 거래내역 패널(F20).
 * 세션 사용자의 로컬 캐시만 읽음.
 * 계좌번호는 어디에도 없음.
 */
@RestController
@RequestMapping("/history")
@Profile(RuntimeProfiles.ENGINE)
class HistoryController(private val history: LookupTradeHistoryUseCase) {
    @GetMapping("/realized")
    fun realized(
        principal: Principal,
        @RequestParam from: LocalDate,
        @RequestParam to: LocalDate,
        @RequestParam(defaultValue = "MONTH") unit: String,
        @RequestParam(required = false) market: String?,
    ): RealizedHistoryResponse =
        RealizedHistoryResponse.of(
            history.realized(principal.userId, queryOf(from, to, unit, market))
        )

    @GetMapping("/orders")
    fun orders(
        principal: Principal,
        @RequestParam from: LocalDate,
        @RequestParam to: LocalDate,
        @RequestParam(required = false) market: String?,
    ): List<OrderListingResponse> =
        history
            .orders(principal.userId, queryOf(from, to, PeriodUnit.CUSTOM.name, market))
            .map(OrderListingResponse::of)

    @GetMapping("/trades")
    fun trades(
        principal: Principal,
        @RequestParam from: LocalDate,
        @RequestParam to: LocalDate,
        @RequestParam(defaultValue = "MONTH") unit: String,
        @RequestParam(required = false) market: String?,
    ): TradeHistoryResponse =
        TradeHistoryResponse(
            history.trades(principal.userId, queryOf(from, to, unit, market)).map(TradeGroupDto::of)
        )

    @GetMapping("/capital-gains")
    fun capitalGains(principal: Principal, @RequestParam year: Int): CapitalGainsResponse {
        if (year !in MIN_YEAR..MAX_YEAR)
            throw InvalidValueException("연도는 $MIN_YEAR~$MAX_YEAR 사이여야 합니다: $year")
        return CapitalGainsResponse.of(history.capitalGains(principal.userId, year))
    }

    // 날짜(YYYY-MM-DD)로 받고 시장별 시간대 해석은 도메인이 함
    private fun queryOf(from: LocalDate, to: LocalDate, unit: String, market: String?) =
        HistoryQuery(
            dates = HistoryDates(from, to),
            unit = enumOf<PeriodUnit>(unit, "묶음 단위"),
            market = market?.let { enumOf<Market>(it, "시장") },
        )

    companion object {
        private const val MIN_YEAR = 2000
        private const val MAX_YEAR = 2100
    }
}
