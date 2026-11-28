package banghak.stock.engine.application.trading

import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.portfolio.CapitalGainsEstimate
import banghak.stock.core.domain.portfolio.HistoryRange
import banghak.stock.core.domain.portfolio.RealizedHistory
import banghak.stock.core.domain.portfolio.TradeGroup
import banghak.stock.core.domain.trading.OrderListing
import banghak.stock.core.port.BrokerOrderStorePort
import banghak.stock.core.port.LotStorePort
import banghak.stock.core.usecase.HistoryQuery
import banghak.stock.core.usecase.LookupTradeHistoryUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.LocalDate
import java.time.ZoneId
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 거래내역(F20).
 * 로컬 캐시만 읽으며 증권사를 호출하지 않음.
 * 캐시보다 과거 구간의 뒤로 적재는 아직 없음(그때까지 캐시에 있는 만큼만 표시됨).
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class TradeHistoryService(
    private val lots: LotStorePort,
    private val orders: BrokerOrderStorePort,
) : LookupTradeHistoryUseCase {
    @Transactional(readOnly = true)
    override fun realized(userId: UserId, query: HistoryQuery): RealizedHistory =
        RealizedHistory.build(
            marketsOf(query).flatMap { market ->
                lots.findDisposals(userId, query.dates.rangeFor(market), market)
            },
            query.unit,
            query.dates,
        )

    @Transactional(readOnly = true)
    override fun orders(userId: UserId, query: HistoryQuery): List<OrderListing> {
        val closed = marketsOf(query).flatMap { closedIn(userId, query, it) }
        val open = orders.findOpen(userId).filter { it.symbol.market in marketsOf(query) }
        return (open + closed).sortedByDescending { it.closedOrUpdatedAt }
    }

    // 열린 주문의 부분 체결도 체결분이므로 포함함.
    // 그 시각은 마지막 기록 시각으로 간주함
    @Transactional(readOnly = true)
    override fun trades(userId: UserId, query: HistoryQuery): List<TradeGroup> {
        val closed = marketsOf(query).flatMap { closedIn(userId, query, it) }
        val openFilled =
            orders.findOpen(userId).filter { order ->
                order.symbol.market in marketsOf(query) &&
                    !order.filledQuantity.isZero &&
                    query.dates.rangeFor(order.symbol.market).contains(order.closedOrUpdatedAt)
            }
        return TradeGroup.build(closed + openFilled, query.unit, query.dates)
    }

    // 같은 날짜라도 시장마다 구간이 다르므로 시장별로 읽어 합침
    private fun closedIn(userId: UserId, query: HistoryQuery, market: Market): List<OrderListing> =
        orders.findClosedBetween(userId, query.dates.rangeFor(market)).filter {
            it.symbol.market == market
        }

    private fun marketsOf(query: HistoryQuery): List<Market> =
        query.market?.let { listOf(it) } ?: Market.entries

    // 양도세 과세 기간은 한국 기준으로 한 해임
    @Transactional(readOnly = true)
    override fun capitalGains(userId: UserId, year: Int): CapitalGainsEstimate {
        val range =
            HistoryRange(
                LocalDate.of(year, 1, 1).atStartOfDay(KST).toInstant(),
                LocalDate.of(year + 1, 1, 1).atStartOfDay(KST).toInstant(),
            )
        return CapitalGainsEstimate.of(year, lots.findDisposals(userId, range, Market.US))
    }

    companion object {
        private val KST: ZoneId = ZoneId.of("Asia/Seoul")
    }
}
