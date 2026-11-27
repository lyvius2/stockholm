package banghak.stock.engine.application.trading

import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.portfolio.BuyOrigin
import banghak.stock.core.domain.portfolio.HistoryDates
import banghak.stock.core.domain.portfolio.PeriodUnit
import banghak.stock.core.domain.portfolio.RealizedTrade
import banghak.stock.core.domain.trading.OrderStatus
import banghak.stock.core.domain.trading.Quantity
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.usecase.HistoryQuery
import banghak.stock.support.fakes.MemoryBrokerOrderStore
import banghak.stock.support.fakes.MemoryLotStore
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class TradeHistoryServiceTest {
    private val lots = MemoryLotStore()
    private val orders = MemoryBrokerOrderStore()
    private val service = TradeHistoryService(lots, orders)
    private val user = TradingFixtures.user
    private val september = HistoryDates(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30))

    private fun realized(symbolMarket: Market, at: String, krw: String?) =
        RealizedTrade(
            disposalId = "D-$at-$symbolMarket",
            symbol =
                if (symbolMarket == Market.KR) TradingFixtures.samsung else TradingFixtures.nvidia,
            brokerOrderId = "B",
            quantity = Quantity.of(1),
            sellPrice = Money.of("10", symbolMarket.currency),
            buyUnitCost = Money.of("9", symbolMarket.currency),
            fee = Money.zero(symbolMarket.currency),
            tax = Money.zero(symbolMarket.currency),
            realized = Money.of("1", symbolMarket.currency),
            realizedKrw = krw?.let { Money.of(it, Currency.KRW) },
            fxPnlKrw = krw?.let { Money.zero(Currency.KRW) },
            holdingDays = 1,
            lotOrigin = BuyOrigin.MANUAL,
            disposedAt = Instant.parse(at),
        )

    @Test
    @DisplayName("손익은 기간·시장으로 거르고, 양도세는 한국 기준 그 해의 미국 종목만 셈")
    fun filtersRealizedAndCapitalGains() {
        lots.realized.add(user to realized(Market.KR, "2026-09-10T01:00:00Z", "1"))
        lots.realized.add(user to realized(Market.US, "2026-09-11T01:00:00Z", "3000000"))
        lots.realized.add(user to realized(Market.US, "2026-10-02T01:00:00Z", "1"))
        lots.realized.add(user to realized(Market.US, "2025-12-31T14:00:00Z", "99"))

        val all = service.realized(user, HistoryQuery(september, PeriodUnit.MONTH, null))
        assertThat(all.summary.count).isEqualTo(2)
        val usOnly = service.realized(user, HistoryQuery(september, PeriodUnit.MONTH, Market.US))
        assertThat(usOnly.summary.count).isEqualTo(1)

        val gains = service.capitalGains(user, 2026)
        assertThat(gains.gainKrw).isEqualTo(Money.of("3000001", Currency.KRW))
        assertThat(gains.taxableKrw).isEqualTo(Money.of("500001", Currency.KRW))
    }

    @Test
    @DisplayName("미국 거래는 미국 동부시간 날짜로 기간에 들어감(한국 시간으로 자르면 빠지는 거래)")
    fun usTradesUseEasternDay() {
        // 9월 30일 ET 23:00 = 10월 1일 03:00Z = 한국 시간 10월 1일 12:00
        lots.realized.add(user to realized(Market.US, "2026-10-01T03:00:00Z", "1"))
        lots.realized.add(user to realized(Market.KR, "2026-10-01T03:00:00Z", "1"))

        val found = service.realized(user, HistoryQuery(september, PeriodUnit.MONTH, null))
        assertThat(found.summary.count).isEqualTo(1)
        assertThat(found.groups.single().trades.single().symbol).isEqualTo(TradingFixtures.nvidia)
    }

    @Test
    @DisplayName("체결내역은 열린 주문 전부와 기간 안에 닫힌 주문을 최신순으로, 매매내역은 열린 부분 체결도 묶음")
    fun listsOrdersAndTrades() {
        val closedInRange =
            TradingFixtures.orderListing("C-1")
                .copy(
                    status = OrderStatus.FILLED,
                    filledQuantity = Quantity.of(10),
                    filledAmount = Money.of("700000", Currency.KRW),
                    closedAt = Instant.parse("2026-09-15T01:00:00Z"),
                )
        val cancelledNoFill =
            TradingFixtures.orderListing("C-2")
                .copy(
                    status = OrderStatus.CANCELLED,
                    filledQuantity = Quantity.ZERO,
                    closedAt = Instant.parse("2026-09-16T01:00:00Z"),
                )
        val closedOutside =
            closedInRange.copy(
                brokerOrderId = "C-3",
                closedAt = Instant.parse("2026-10-05T01:00:00Z"),
            )
        val open =
            TradingFixtures.orderListing("O-1")
                .copy(
                    status = OrderStatus.PENDING,
                    filledQuantity = Quantity.ZERO,
                    updatedAt = Instant.parse("2026-09-20T01:00:00Z"),
                )
        val openPartial =
            TradingFixtures.orderListing("O-2")
                .copy(
                    status = OrderStatus.PARTIALLY_FILLED,
                    filledQuantity = Quantity.of(4),
                    filledAmount = Money.of("296800", Currency.KRW),
                    updatedAt = Instant.parse("2026-09-21T01:00:00Z"),
                )
        orders.listings += listOf(closedInRange, cancelledNoFill, closedOutside, open, openPartial)

        val listed = service.orders(user, HistoryQuery(september, PeriodUnit.CUSTOM, null))
        assertThat(listed.map { it.brokerOrderId }).containsExactly("O-2", "O-1", "C-2", "C-1")

        val groups = service.trades(user, HistoryQuery(september, PeriodUnit.MONTH, null))
        assertThat(groups).hasSize(1)
        assertThat(groups.single().orders.map { it.brokerOrderId }).containsExactly("O-2", "C-1")
        assertThat(groups.single().buyAmount.of(Currency.KRW))
            .isEqualTo(Money.of("996800", Currency.KRW))
    }
}
