package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.portfolio.BuyOrigin
import banghak.stock.core.domain.portfolio.CapitalGainsEstimate
import banghak.stock.core.domain.portfolio.HistoryDates
import banghak.stock.core.domain.portfolio.PeriodUnit
import banghak.stock.core.domain.portfolio.RealizedHistory
import banghak.stock.core.domain.portfolio.RealizedTrade
import banghak.stock.core.domain.portfolio.TradeGroup
import banghak.stock.core.domain.trading.OrderListing
import banghak.stock.core.domain.trading.OrderStatus
import banghak.stock.core.domain.trading.Quantity
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.usecase.HistoryQuery
import banghak.stock.core.usecase.LookupTradeHistoryUseCase
import banghak.stock.engine.adapter.`in`.web.history.HistoryController
import banghak.stock.support.web.ApiTestSupport
import banghak.stock.support.web.ApiTestSupport.assertConforms
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/** 거래내역 API가 조회 조건을 해석해 usecase에 넘기고 스키마에 맞는 응답을 돌려줌. */
class HistoryApiTest {
    private val queries = mutableListOf<HistoryQuery>()
    private val range = HistoryDates(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 30))
    private val usTrade =
        RealizedTrade(
            disposalId = "D-1",
            symbol = TradingFixtures.nvidia,
            brokerOrderId = "B-9",
            quantity = Quantity.of(BigDecimalOf("10")),
            sellPrice = Money.of("16.22", Currency.USD),
            buyUnitCost = Money.of("15.10", Currency.USD),
            fee = Money.of("0.38", Currency.USD),
            tax = Money.zero(Currency.USD),
            realized = Money.of("10.82", Currency.USD),
            realizedKrw = Money.of("15000", Currency.KRW),
            fxPnlKrw = Money.of("200", Currency.KRW),
            holdingDays = 1,
            lotOrigin = BuyOrigin.AI_RECOMMENDED,
            disposedAt = Instant.parse("2026-09-25T01:00:00Z"),
        )
    private val filled: OrderListing =
        TradingFixtures.orderListing("C-1")
            .copy(
                status = OrderStatus.FILLED,
                filledQuantity = Quantity.of(10),
                filledAmount = Money.of("742000", Currency.KRW),
                closedAt = Instant.parse("2026-09-15T01:00:00Z"),
                fee = Money.of("110", Currency.KRW),
                tax = Money.zero(Currency.KRW),
            )
    private val usecase =
        object : LookupTradeHistoryUseCase {
            override fun realized(userId: UserId, query: HistoryQuery): RealizedHistory {
                queries += query
                return RealizedHistory.build(listOf(usTrade), query.unit, query.dates)
            }

            override fun orders(userId: UserId, query: HistoryQuery): List<OrderListing> {
                queries += query
                return listOf(filled)
            }

            override fun trades(userId: UserId, query: HistoryQuery): List<TradeGroup> {
                queries += query
                return TradeGroup.build(listOf(filled), query.unit, query.dates)
            }

            override fun capitalGains(userId: UserId, year: Int) =
                CapitalGainsEstimate.of(year, listOf(usTrade))
        }
    private val mvc = ApiTestSupport.mockMvc(HistoryController(usecase))

    @Test
    @DisplayName("손익은 기간·단위·시장을 받아 요약과 묶음을 돌려줌")
    fun realized() {
        val body =
            mvc.perform(
                    get("/history/realized")
                        .param("from", "2026-09-01")
                        .param("to", "2026-09-30")
                        .param("unit", "DAY")
                        .param("market", "US")
                )
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.summary.realized.USD.amount").value("10.82"))
                .andExpect(jsonPath("$.summary.tradePnlKrw.amount").value("14800"))
                .andExpect(jsonPath("$.groups[0].key.label").value("2026.09.24"))
                .andExpect(jsonPath("$.groups[0].trades[0].lotOrigin").value("AI_RECOMMENDED"))
                .andExpect(jsonPath("$.groups[0].trades[0].disposalId").value("D-1"))
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-realized-history")
        assertThat(queries.single()).isEqualTo(HistoryQuery(range, PeriodUnit.DAY, Market.US))
    }

    @Test
    @DisplayName("체결내역·매매내역·양도세도 스키마에 맞고, 단위를 안 주면 월별")
    fun ordersTradesAndGains() {
        val orders =
            mvc.perform(
                    get("/history/orders").param("from", "2026-09-01").param("to", "2026-09-30")
                )
                .andExpect(status().isOk)
                .andExpect(jsonPath("$[0].fee.amount").value("110"))
                .andReturn()
                .response
                .contentAsString
        assertConforms(orders.removePrefix("[").removeSuffix("]"), "api-order-listing")

        val trades =
            mvc.perform(
                    get("/history/trades").param("from", "2026-09-01").param("to", "2026-09-30")
                )
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.groups[0].key.label").value("2026.09"))
                .andExpect(jsonPath("$.groups[0].buyAmount.KRW.amount").value("742000"))
                .andReturn()
                .response
                .contentAsString
        assertConforms(trades, "api-trade-history")
        assertThat(queries.last().unit).isEqualTo(PeriodUnit.MONTH)

        val gains =
            mvc.perform(get("/history/capital-gains").param("year", "2026"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.taxableKrw.amount").value("0"))
                .andExpect(jsonPath("$.taxRate").value("0.22"))
                .andReturn()
                .response
                .contentAsString
        assertConforms(gains, "api-capital-gains")
    }

    @Test
    @DisplayName("끝이 시작보다 앞서거나 모르는 단위면 400")
    fun rejectsBadQuery() {
        mvc.perform(get("/history/realized").param("from", "2026-10-01").param("to", "2026-09-01"))
            .andExpect(status().isBadRequest)
        mvc.perform(
                get("/history/trades")
                    .param("from", "2026-09-01")
                    .param("to", "2026-09-30")
                    .param("unit", "WEEK")
            )
            .andExpect(status().isBadRequest)
    }
}

private fun BigDecimalOf(text: String) = java.math.BigDecimal(text)
