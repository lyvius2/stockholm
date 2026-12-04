package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.market.DividendAmount
import banghak.stock.core.domain.market.DividendHistory
import banghak.stock.core.domain.market.DividendKind
import banghak.stock.core.domain.market.DividendPayment
import banghak.stock.core.domain.market.DividendYieldPoint
import banghak.stock.core.domain.market.FinancialStatements
import banghak.stock.core.domain.market.FinancialYear
import banghak.stock.core.domain.market.StatementBasis
import banghak.stock.core.domain.market.StockDividends
import banghak.stock.core.domain.market.StockFinancials
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.domain.trading.TradingFixtures.krw
import banghak.stock.core.usecase.BrowseDividendsUseCase
import banghak.stock.core.usecase.BrowseFinancialsUseCase
import banghak.stock.engine.adapter.`in`.web.knowledge.FinancialsController
import banghak.stock.support.web.ApiTestSupport
import banghak.stock.support.web.ApiTestSupport.assertConforms
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/** 재무제표·배당 API가 항목과 데몬이 계산한 비율을 실어 주고 스키마에 맞음. */
class FinancialsApiTest {
    private val usecase =
        object : BrowseFinancialsUseCase {
            override fun annual(symbol: Symbol): StockFinancials? =
                if (symbol != TradingFixtures.samsung) null
                else
                    StockFinancials(
                        symbol,
                        FinancialStatements(
                            StatementBasis.CONSOLIDATED,
                            "20260311000001",
                            listOf(year(2025, "1000"), year(2024, "800").copy(grossProfit = null)),
                        ),
                        Instant.parse("2026-12-03T00:00:00Z"),
                        "https://dart.fss.or.kr/dsaf001/main.do?rcpNo=20260311000001",
                    )
        }
    private val dividends =
        object : BrowseDividendsUseCase {
            override fun history(symbol: Symbol): StockDividends? =
                if (symbol != TradingFixtures.samsung) null
                else StockDividends(symbol, sampleHistory(), Instant.parse("2026-12-03T00:00:00Z"))
        }
    private val mvc = ApiTestSupport.mockMvc(FinancialsController(usecase, dividends))

    @Test
    @DisplayName("연도별 항목과 매출 증가율·영업이익률·부채비율·ROE를 실어 주고, 모르는 값은 null, 보고서가 없으면 404")
    fun annualFinancials() {
        val body =
            mvc.perform(
                    get("/fundamentals/financials").param("market", "KR").param("code", "005930")
                )
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.basis").value("CONSOLIDATED"))
                .andExpect(jsonPath("$.years[0].revenue.amount").value("1000"))
                .andExpect(jsonPath("$.years[0].revenueGrowth").value("0.25"))
                .andExpect(jsonPath("$.years[0].operatingMargin").value("0.15"))
                .andExpect(jsonPath("$.years[0].debtRatio").value("0.5"))
                .andExpect(jsonPath("$.years[0].returnOnEquity").value("0.3"))
                .andExpect(jsonPath("$.years[1].revenueGrowth").value(null))
                .andExpect(jsonPath("$.years[1].grossProfit").value(null))
                .andExpect(
                    jsonPath("$.url")
                        .value("https://dart.fss.or.kr/dsaf001/main.do?rcpNo=20260311000001")
                )
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-financials")

        mvc.perform(get("/fundamentals/financials").param("market", "KR").param("code", "000660"))
            .andExpect(status().isNotFound)
    }

    @Test
    @DisplayName("배당은 주기·직전 배당·평균 수익률·추이·다음 배당·내역을 실어 주고, 모르는 값은 null, 법인을 찾지 못하면 404")
    fun dividendHistory() {
        val body =
            mvc.perform(
                    get("/fundamentals/dividends").param("market", "KR").param("code", "005930")
                )
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.paymentsPerYear").value(4))
                .andExpect(jsonPath("$.recordMonths[0]").value(3))
                .andExpect(jsonPath("$.latest.recordDate").value("2026-09-30"))
                .andExpect(jsonPath("$.latest.payableOn").value("2026-11-27"))
                .andExpect(jsonPath("$.latest.perShare.amount").value("361"))
                .andExpect(jsonPath("$.latest.kind").value("QUARTERLY"))
                .andExpect(jsonPath("$.latest.trailingYield").value("0.0123"))
                .andExpect(
                    jsonPath("$.latest.url")
                        .value("https://dart.fss.or.kr/dsaf001/main.do?rcpNo=20261029800001")
                )
                .andExpect(jsonPath("$.averageAnnualYield").value("0.021"))
                .andExpect(jsonPath("$.yieldTrend[0].day").value("2026-11-26"))
                .andExpect(jsonPath("$.yieldTrend[0].trailingYield").value("0.0125"))
                .andExpect(jsonPath("$.upcoming").value(null))
                .andExpect(jsonPath("$.payments[1].payableOn").value(null))
                .andExpect(jsonPath("$.payments[1].trailingYield").value(null))
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-dividends")

        mvc.perform(get("/fundamentals/dividends").param("market", "KR").param("code", "000660"))
            .andExpect(status().isNotFound)
    }

    private fun sampleHistory(): DividendHistory {
        val latest =
            DividendPayment(
                recordDate = LocalDate.of(2026, 9, 30),
                payableOn = LocalDate.of(2026, 11, 27),
                perShare = DividendAmount(BigDecimal("361"), Currency.KRW),
                kind = DividendKind.QUARTERLY,
                receiptNo = "20261029800001",
                trailingYield = Percent.ofRatio("0.0123"),
            )
        val yearEnd =
            latest.copy(
                recordDate = LocalDate.of(2025, 12, 31),
                payableOn = null,
                kind = DividendKind.YEAR_END,
                trailingYield = null,
            )
        return DividendHistory(
            payments = listOf(latest, yearEnd),
            paymentsPerYear = 4,
            recordMonths = listOf(3, 6, 9, 12),
            latest = latest,
            averageAnnualYield = Percent.ofRatio("0.021"),
            yieldTrend =
                listOf(DividendYieldPoint(LocalDate.of(2026, 11, 26), Percent.ofRatio("0.0125"))),
            upcoming = null,
        )
    }

    private fun year(year: Int, revenue: String) =
        FinancialYear(
            year = year,
            revenue = krw(revenue),
            grossProfit = krw("400"),
            operatingIncome = krw("150"),
            netIncome = krw("120"),
            assets = krw("600"),
            liabilities = krw("200"),
            equity = krw("400"),
            earningsPerShare = krw("10"),
        )
}
