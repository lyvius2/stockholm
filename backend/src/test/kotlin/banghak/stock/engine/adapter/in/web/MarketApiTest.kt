package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.market.IndexCode
import banghak.stock.core.domain.market.IndexEntry
import banghak.stock.core.domain.market.IndexQuote
import banghak.stock.core.domain.market.IndexSetChoice
import banghak.stock.core.domain.market.IndexSetState
import banghak.stock.core.domain.market.IndexSourceState
import banghak.stock.core.domain.market.IndexTicker
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.MarketSession
import banghak.stock.core.domain.market.Mover
import banghak.stock.core.domain.market.MoverBoard
import banghak.stock.core.domain.market.RankChange
import banghak.stock.core.domain.market.StockFlags
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.market.TradingSpan
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.domain.trading.Chart
import banghak.stock.core.domain.trading.ChartBar
import banghak.stock.core.domain.trading.ChartResolution
import banghak.stock.core.domain.trading.DaySummary
import banghak.stock.core.domain.trading.OrderBook
import banghak.stock.core.domain.trading.PriceChange
import banghak.stock.core.domain.trading.Quantity
import banghak.stock.core.domain.trading.Quote
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.domain.trading.TradingFixtures.krw
import banghak.stock.core.usecase.ChartQuery
import banghak.stock.core.usecase.LoadChartUseCase
import banghak.stock.core.usecase.LookupDaySummaryUseCase
import banghak.stock.core.usecase.LookupIndexTickerUseCase
import banghak.stock.core.usecase.LookupMarketSessionsUseCase
import banghak.stock.core.usecase.LookupMoversUseCase
import banghak.stock.core.usecase.LookupQuoteUseCase
import banghak.stock.core.usecase.MarketSessionState
import banghak.stock.engine.adapter.`in`.web.market.MarketController
import banghak.stock.support.web.ApiTestSupport
import banghak.stock.support.web.ApiTestSupport.assertConforms
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/** 공용 시세 REST가 질의를 usecase에 그대로 넘기고 응답이 protocol 스키마에 맞음. */
class MarketApiTest {
    private val queries = mutableListOf<ChartQuery>()
    private var chart: Chart = Chart(emptyList(), emptyMap(), emptyList(), null)
    private var board: () -> MoverBoard = { throw MarketDataUnavailableException("랭킹 없음") }
    private val charts =
        object : LoadChartUseCase {
            override fun chart(query: ChartQuery): Chart {
                queries += query
                return chart
            }
        }
    private val movers =
        object : LookupMoversUseCase {
            override fun board(market: Market): MoverBoard = board()
        }
    private val indexTicker =
        object : LookupIndexTickerUseCase {
            override fun current(): IndexTicker = ticker
        }
    private val quotes =
        object : LookupQuoteUseCase {
            override fun quote(symbol: Symbol) = Quote(symbol, krw("74300"), asOf)

            override fun orderBook(symbol: Symbol) =
                OrderBook(
                    symbol,
                    listOf(OrderBook.Level(krw("74400"), Quantity.of(10))),
                    listOf(OrderBook.Level(krw("74300"), Quantity.of(5))),
                    asOf,
                )
        }
    private var summary: () -> DaySummary = { throw MarketDataUnavailableException("일봉 없음") }
    private val daySummaries =
        object : LookupDaySummaryUseCase {
            override fun summary(symbol: Symbol): DaySummary = summary()

            override fun changeOf(quote: Quote): PriceChange? =
                PriceChange(krw("-700"), Percent.ofRatio("-0.009333"))
        }
    private val sessions =
        object : LookupMarketSessionsUseCase {
            override fun current() =
                listOf(
                    MarketSessionState(
                        Market.KR,
                        MarketSession.REGULAR,
                        true,
                        TradingSpan(
                            Instant.parse("2026-10-05T23:00:00Z"),
                            Instant.parse("2026-10-06T11:00:00Z"),
                        ),
                    ),
                    MarketSessionState(Market.US, MarketSession.CLOSED, false, null),
                )
        }
    private val mvc =
        ApiTestSupport.mockMvc(
            MarketController(charts, movers, indexTicker, quotes, sessions, daySummaries)
        )

    @Test
    @DisplayName("현재가·호가 단건은 종목을 붙여 돌려주고 스키마에 맞음")
    fun quoteAndOrderBook() {
        val quote =
            mvc.perform(get("/market/quote").param("market", "KR").param("code", "005930"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.last.amount").value("74300"))
                .andExpect(jsonPath("$.change.amount.amount").value("-700"))
                .andExpect(jsonPath("$.change.rate").value("-0.009333"))
                .andReturn()
                .response
                .contentAsString
        assertConforms(quote, "api-quote")

        val book =
            mvc.perform(get("/market/order-book").param("market", "KR").param("code", "005930"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.asks[0].quantity").value("10"))
                .andExpect(jsonPath("$.bids[0].price.amount").value("74300"))
                .andReturn()
                .response
                .contentAsString
        assertConforms(book, "api-order-book")
    }

    @Test
    @DisplayName("하루 요약은 시가·고가·저가·거래량과 전일 종가·등락을 실어 주고, 일봉이 없으면 503")
    fun daySummaryAndUnavailable() {
        mvc.perform(get("/market/day-summary").param("market", "KR").param("code", "005930"))
            .andExpect(status().isServiceUnavailable)

        summary = {
            DaySummary(
                symbol = TradingFixtures.samsung,
                tradingDay = LocalDate.of(2026, 10, 5),
                open = krw("75000"),
                high = krw("75500"),
                low = krw("74000"),
                close = krw("74300"),
                volume = Quantity.of(1234567),
                previousClose = krw("75000"),
                isDelayed = false,
            )
        }
        val body =
            mvc.perform(get("/market/day-summary").param("market", "KR").param("code", "005930"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.tradingDay").value("2026-10-05"))
                .andExpect(jsonPath("$.volume").value("1234567"))
                .andExpect(jsonPath("$.previousClose.amount").value("75000"))
                .andExpect(jsonPath("$.change.amount.amount").value("-700"))
                .andExpect(jsonPath("$.change.rate").value("-0.009333"))
                .andExpect(jsonPath("$.isDelayed").value(false))
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-day-summary")
    }

    @Test
    @DisplayName("차트는 종목·봉 단위·조회 위치·봉 수를 그대로 묻고 봉·평균·다음 위치를 돌려줌")
    fun chartQueryAndResponse() {
        val first = Instant.parse("2026-10-05T00:00:00Z")
        val second = Instant.parse("2026-10-05T00:05:00Z")
        chart =
            Chart(
                bars = listOf(bar(first, "70000"), bar(second, "70500")),
                closeAverages = mapOf(5 to listOf(null, krw("70250"))),
                volumeAverage = listOf(null, BigDecimal("1.50")),
                nextBefore = first,
                isDelayed = true,
            )

        val body =
            mvc.perform(
                    get("/market/chart")
                        .param("market", "KR")
                        .param("code", "005930")
                        .param("resolution", "MINUTE_5")
                        .param("before", "2026-10-05T01:00:00Z")
                        .param("count", "2")
                )
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.bars[1].close.amount").value("70500"))
                .andExpect(jsonPath("$.closeAverages.5[0]").value(null))
                .andExpect(jsonPath("$.closeAverages.5[1].amount").value("70250"))
                .andExpect(jsonPath("$.volumeAverage[1]").value("1.50"))
                .andExpect(jsonPath("$.nextBefore").value("2026-10-05T00:00:00Z"))
                .andExpect(jsonPath("$.isDelayed").value(true))
                .andReturn()
                .response
                .contentAsString

        assertThat(queries)
            .containsExactly(
                ChartQuery(
                    TradingFixtures.samsung,
                    ChartResolution.MINUTE_5,
                    Instant.parse("2026-10-05T01:00:00Z"),
                    2,
                )
            )
        assertConforms(body, "api-chart")
    }

    @Test
    @DisplayName("봉 수를 주지 않으면 300개를 묻고, 모르는 봉 단위는 400")
    fun chartDefaultsAndBadResolution() {
        mvc.perform(
                get("/market/chart")
                    .param("market", "KR")
                    .param("code", "005930")
                    .param("resolution", "DAY")
            )
            .andExpect(status().isOk)
        assertThat(queries.single().count).isEqualTo(300)
        assertThat(queries.single().before).isNull()

        val error =
            mvc.perform(
                    get("/market/chart")
                        .param("market", "KR")
                        .param("code", "005930")
                        .param("resolution", "MINUTE_7")
                )
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.code").value("InvalidValueException"))
                .andReturn()
                .response
                .contentAsString
        assertConforms(error, "api-error")
    }

    @Test
    @DisplayName("급등락 판은 순위 변동·플래그까지 실어 주고, 랭킹을 못 받으면 503")
    fun moversBoardAndUnavailable() {
        val asOf = Instant.parse("2026-10-05T01:00:00Z")
        board = {
            MoverBoard(
                market = Market.KR,
                gainers =
                    listOf(
                        Mover(
                            rank = 1,
                            symbol = TradingFixtures.samsung,
                            last = krw("77000"),
                            changeRate = Percent.ofRatio("0.1"),
                            tradingVolume = BigDecimal("1200000"),
                            rankChange = RankChange.Up(2),
                            flags = flags(asOf),
                        )
                    ),
                losers = emptyList(),
                session = MarketSession.REGULAR,
                asOf = asOf,
                isDelayed = false,
            )
        }

        val body =
            mvc.perform(get("/market/movers").param("market", "KR"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.gainers[0].rankChange.kind").value("UP"))
                .andExpect(jsonPath("$.gainers[0].rankChange.places").value(2))
                .andExpect(jsonPath("$.gainers[0].changeRate").value("0.1"))
                .andExpect(jsonPath("$.gainers[0].flags.isTradingHalted").value(null))
                .andExpect(jsonPath("$.session").value("REGULAR"))
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-mover-board")

        board = { throw MarketDataUnavailableException("랭킹 없음") }
        mvc.perform(get("/market/movers").param("market", "US"))
            .andExpect(status().isServiceUnavailable)
            .andExpect(jsonPath("$.code").value("MarketDataUnavailableException"))
    }

    @Test
    @DisplayName("장 상태는 시장별 세션과 달력을 아는지, 장중 차트가 잡을 거래일 구간을 돌려주고 스키마에 맞음")
    fun marketSessionsConform() {
        val body =
            mvc.perform(get("/market/sessions"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.sessions[0].market").value("KR"))
                .andExpect(jsonPath("$.sessions[0].session").value("REGULAR"))
                .andExpect(jsonPath("$.sessions[0].dayOpensAt").value("2026-10-05T23:00:00Z"))
                .andExpect(jsonPath("$.sessions[0].dayClosesAt").value("2026-10-06T11:00:00Z"))
                .andExpect(jsonPath("$.sessions[1].isKnown").value(false))
                .andExpect(jsonPath("$.sessions[1].dayOpensAt").value(null))
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-market-sessions")
    }

    @Test
    @DisplayName("지수 티커는 스트림과 같은 모양으로 돌려줌")
    fun indexTickerMatchesStreamShape() {
        val body =
            mvc.perform(get("/market/index-ticker"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.market").value("KR"))
                .andExpect(jsonPath("$.entries[0].state").value("FRESH"))
                .andExpect(jsonPath("$.entries[1].quote").value(null))
                .andExpect(jsonPath("$.isDelayed").value(true))
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-index-ticker")
    }

    private fun bar(openTime: Instant, close: String) =
        ChartBar(
            symbol = TradingFixtures.samsung,
            resolution = ChartResolution.MINUTE_5,
            openTime = openTime,
            open = krw("70000"),
            high = krw("71000"),
            low = krw("69500"),
            close = krw(close),
            volume = Quantity.of(1000),
        )

    private fun flags(asOf: Instant) =
        StockFlags(
            symbol = TradingFixtures.samsung,
            isInvestmentWarning = false,
            isInvestmentRisk = false,
            isOverheated = true,
            isLiquidationTrading = false,
            isViStatic = false,
            isViDynamic = false,
            hasUnknownWarning = false,
            isTradingHalted = null,
            isAdministrative = false,
            asOf = asOf,
        )

    companion object {
        private val asOf = Instant.parse("2026-10-05T01:00:00Z")
        private val ticker =
            IndexTicker(
                IndexSetChoice(Market.KR, IndexSetState.OPEN),
                listOf(
                    IndexEntry(
                        IndexCode.KOSPI,
                        IndexQuote.of(
                            IndexCode.KOSPI,
                            BigDecimal("2500.12"),
                            BigDecimal("2480.00"),
                            asOf,
                            false,
                            null,
                            "TOSS",
                        ),
                        IndexSourceState.FRESH,
                    ),
                    IndexEntry(IndexCode.KOSDAQ, null, IndexSourceState.DELAYED),
                    IndexEntry(IndexCode.NIKKEI225, null, IndexSourceState.UNCONFIGURED),
                ),
                asOf,
            )
    }
}
