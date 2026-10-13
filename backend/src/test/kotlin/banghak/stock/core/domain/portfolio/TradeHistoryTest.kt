package banghak.stock.core.domain.portfolio

import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.trading.Quantity
import banghak.stock.core.domain.trading.TradingFixtures
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

class TradeHistoryTest {
    private val range = HistoryDates(LocalDate.of(2026, 7, 1), LocalDate.of(2026, 9, 30))

    private fun trade(
        symbol: Symbol,
        disposedAt: String,
        realized: String,
        buyUnitCost: String = "100",
        quantity: String = "10",
        realizedKrw: String? = realized,
        fxPnlKrw: String? = "0",
    ): RealizedTrade {
        val currency = symbol.market.currency
        return RealizedTrade(
            disposalId = "D-$disposedAt",
            symbol = symbol,
            brokerOrderId = "B-1",
            quantity = Quantity.of(BigDecimal(quantity)),
            sellPrice = Money.of("110", currency),
            buyUnitCost = Money.of(buyUnitCost, currency),
            fee = Money.of("1", currency),
            tax = Money.of("2", currency),
            realized = Money.of(realized, currency),
            realizedKrw = realizedKrw?.let { Money.of(it, Currency.KRW) },
            fxPnlKrw = fxPnlKrw?.let { Money.of(it, Currency.KRW) },
            holdingDays = 3,
            lotOrigin = BuyOrigin.MANUAL,
            disposedAt = Instant.parse(disposedAt),
        )
    }

    @Nested
    @DisplayName("묶음 날짜")
    inner class Grouping {
        @Test
        @DisplayName("같은 순간이라도 국내는 한국 시간, 미국은 미국 동부시간 날짜로 묶임")
        fun groupsByMarketZone() {
            // 2026-09-25 01:00Z = KST 09-25 10:00, ET 09-24 21:00
            val at = Instant.parse("2026-09-25T01:00:00Z")
            assertThat(PeriodGrouping.keyOf(at, Market.KR, PeriodUnit.DAY, range).label)
                .isEqualTo("2026.09.25")
            assertThat(PeriodGrouping.keyOf(at, Market.US, PeriodUnit.DAY, range).label)
                .isEqualTo("2026.09.24")
            assertThat(PeriodGrouping.keyOf(at, Market.KR, PeriodUnit.MONTH, range).label)
                .isEqualTo("2026.09")
            assertThat(PeriodGrouping.keyOf(at, Market.KR, PeriodUnit.QUARTER, range).label)
                .isEqualTo("2026 Q3")
            assertThat(PeriodGrouping.keyOf(at, Market.US, PeriodUnit.CUSTOM, range).label)
                .isEqualTo("2026.07.01 ~ 2026.09.30")
        }

        @Test
        @DisplayName("묶음은 최신순이고 묶음 안도 최신순이며 요약은 묶음마다 따로")
        fun ordersGroupsNewestFirst() {
            val history =
                RealizedHistory.build(
                    listOf(
                        trade(TradingFixtures.samsung, "2026-08-10T01:00:00Z", "100"),
                        trade(TradingFixtures.samsung, "2026-09-02T01:00:00Z", "50"),
                        trade(TradingFixtures.samsung, "2026-09-20T01:00:00Z", "-30"),
                    ),
                    PeriodUnit.MONTH,
                    range,
                )

            assertThat(history.groups.map { it.key.label }).containsExactly("2026.09", "2026.08")
            assertThat(history.groups[0].trades.map { it.realized.amount.toPlainString() })
                .containsExactly("-30", "50")
            assertThat(history.groups[0].summary.realized.of(Currency.KRW))
                .isEqualTo(Money.of("20", Currency.KRW))
            assertThat(history.summary.count).isEqualTo(3)
            assertThat(history.summary.realizedKrw).isEqualTo(Money.of("120", Currency.KRW))
        }
    }

    @Test
    @DisplayName("같은 날짜 구간이라도 국내는 한국 시간, 미국은 미국 동부시간의 하루로 해석됨")
    fun datesResolvePerMarket() {
        val day = HistoryDates(LocalDate.of(2026, 9, 24), LocalDate.of(2026, 9, 24))
        assertThat(day.rangeFor(Market.KR))
            .isEqualTo(
                HistoryRange(
                    Instant.parse("2026-09-23T15:00:00Z"),
                    Instant.parse("2026-09-24T15:00:00Z"),
                )
            )
        // 9월 24일 ET(서머타임, UTC-4) = 24일 04:00Z ~ 25일 04:00Z
        assertThat(day.rangeFor(Market.US))
            .isEqualTo(
                HistoryRange(
                    Instant.parse("2026-09-24T04:00:00Z"),
                    Instant.parse("2026-09-25T04:00:00Z"),
                )
            )
        assertThatThrownBy { HistoryDates(LocalDate.of(2026, 9, 25), LocalDate.of(2026, 9, 24)) }
            .isInstanceOf(banghak.stock.core.domain.error.InvalidValueException::class.java)
    }

    @Nested
    @DisplayName("요약 계산")
    inner class Summary {
        @Test
        @DisplayName("통화별로 따로 더하고, 매입원가 통화가 하나일 때만 수익률을 냄")
        fun sumsPerCurrency() {
            val kr =
                trade(TradingFixtures.samsung, "2026-09-02T01:00:00Z", "100", buyUnitCost = "100")
            val us =
                trade(TradingFixtures.nvidia, "2026-09-03T01:00:00Z", "5", realizedKrw = "7000")

            val mixed = RealizedSummary.of(listOf(kr, us))
            assertThat(mixed.realized.byCurrency.keys)
                .containsExactlyInAnyOrder(Currency.KRW, Currency.USD)
            assertThat(mixed.buyAmount.of(Currency.KRW)).isEqualTo(Money.of("1000", Currency.KRW))
            assertThat(mixed.returnRate).isNull()
            assertThat(mixed.realizedKrw).isEqualTo(Money.of("7100", Currency.KRW))

            val single = RealizedSummary.of(listOf(kr))
            assertThat(single.returnRate?.ratio).isEqualByComparingTo(BigDecimal("0.1"))
        }

        @Test
        @DisplayName("환율을 모르는 거래가 하나라도 있으면 원화 합계는 null, 매매손익 = 원화 실현손익 − 환차손익")
        fun krwTotalsNullWhenAnyUnknown() {
            val known =
                trade(
                    TradingFixtures.nvidia,
                    "2026-09-03T01:00:00Z",
                    "5",
                    realizedKrw = "7000",
                    fxPnlKrw = "300",
                )
            val unknown =
                trade(
                    TradingFixtures.nvidia,
                    "2026-09-04T01:00:00Z",
                    "5",
                    realizedKrw = null,
                    fxPnlKrw = null,
                )

            assertThat(known.tradePnlKrw).isEqualTo(Money.of("6700", Currency.KRW))
            assertThat(RealizedSummary.of(listOf(known)).tradePnlKrw)
                .isEqualTo(Money.of("6700", Currency.KRW))
            val summary = RealizedSummary.of(listOf(known, unknown))
            assertThat(summary.realizedKrw).isNull()
            assertThat(summary.tradePnlKrw).isNull()
            assertThat(summary.realized.of(Currency.USD)).isEqualTo(Money.of("10", Currency.USD))
        }

        @Test
        @DisplayName("매입원가가 0 이면 수익률은 없음")
        fun noRateWhenZeroCost() {
            val free =
                trade(TradingFixtures.samsung, "2026-09-02T01:00:00Z", "100", buyUnitCost = "0")
            assertThat(free.returnRate).isNull()
            assertThat(RealizedSummary.of(listOf(free)).returnRate).isNull()
        }
    }

    @Nested
    @DisplayName("양도세 안내")
    inner class CapitalGains {
        @Test
        @DisplayName("기본공제 아래면 대상 0, 위면 초과분의 22%, 환율 모르는 거래가 있으면 null")
        fun estimates() {
            val small =
                trade(TradingFixtures.nvidia, "2026-03-01T01:00:00Z", "5", realizedKrw = "1000000")
            assertThat(CapitalGainsEstimate.of(2026, listOf(small)).taxableKrw)
                .isEqualTo(Money.zero(Currency.KRW))
            assertThat(CapitalGainsEstimate.of(2026, listOf(small)).estimatedTaxKrw)
                .isEqualTo(Money.zero(Currency.KRW))

            val big =
                trade(TradingFixtures.nvidia, "2026-03-01T01:00:00Z", "5", realizedKrw = "3500000")
            val estimate = CapitalGainsEstimate.of(2026, listOf(big))
            assertThat(estimate.taxableKrw).isEqualTo(Money.of("1000000", Currency.KRW))
            assertThat(estimate.estimatedTaxKrw).isEqualTo(Money.of("220000", Currency.KRW))

            val unknown =
                trade(TradingFixtures.nvidia, "2026-03-02T01:00:00Z", "5", realizedKrw = null)
            assertThat(CapitalGainsEstimate.of(2026, listOf(big, unknown)).gainKrw).isNull()
        }
    }
}
