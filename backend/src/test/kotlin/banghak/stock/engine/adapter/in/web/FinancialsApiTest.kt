package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.market.FinancialStatements
import banghak.stock.core.domain.market.FinancialYear
import banghak.stock.core.domain.market.StatementBasis
import banghak.stock.core.domain.market.StockFinancials
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.domain.trading.TradingFixtures.krw
import banghak.stock.core.usecase.BrowseFinancialsUseCase
import banghak.stock.engine.adapter.`in`.web.knowledge.FinancialsController
import banghak.stock.support.web.ApiTestSupport
import banghak.stock.support.web.ApiTestSupport.assertConforms
import java.time.Instant
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/** 재무제표 API가 항목과 데몬이 계산한 비율을 실어 주고 스키마에 맞음. */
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
                    )
        }
    private val mvc = ApiTestSupport.mockMvc(FinancialsController(usecase))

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
