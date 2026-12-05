package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.market.Dated
import banghak.stock.core.domain.market.InvestorGroup
import banghak.stock.core.domain.market.MarginLoanTrend
import banghak.stock.core.domain.market.NetBuySum
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.market.TradingTrend
import banghak.stock.core.domain.market.TradingTrendSummary
import banghak.stock.core.domain.market.TradingTrendView
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.usecase.BrowseTradingTrendUseCase
import banghak.stock.engine.adapter.`in`.web.market.TradingTrendController
import banghak.stock.support.web.ApiTestSupport
import banghak.stock.support.web.ApiTestSupport.assertConforms
import java.math.BigDecimal
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/** 수급 요약 API가 종목을 그대로 묻고 스키마에 맞는 응답을 돌려줌. */
class TradingTrendApiTest {
    private val asked = mutableListOf<Symbol>()
    private val friday = LocalDate.of(2026, 12, 4)
    private var view = TradingTrendView(TradingTrend(emptyList()).summary(), isDelayed = true)
    private val usecase =
        object : BrowseTradingTrendUseCase {
            override fun trend(symbol: Symbol): TradingTrendView {
                asked += symbol
                if (symbol.market != TradingFixtures.samsung.market)
                    throw InvalidValueException("수급은 국내 종목만 볼 수 있습니다")
                return view
            }
        }
    private val mvc = ApiTestSupport.mockMvc(TradingTrendController(usecase))

    @Test
    @DisplayName("수급 요약은 수량과 비율을 문자열로 싣고 항목마다 기준일을 붙임")
    fun returnsSummary() {
        view =
            TradingTrendView(
                TradingTrendSummary(
                    friday,
                    false,
                    listOf(
                        NetBuySum(InvestorGroup.INDIVIDUAL, BigDecimal("714660"), null, null),
                        NetBuySum(
                            InvestorGroup.FOREIGNER,
                            BigDecimal("-2262327"),
                            BigDecimal("-100"),
                            BigDecimal("2500000"),
                        ),
                        NetBuySum(InvestorGroup.INSTITUTION, null, null, null),
                    ),
                    Dated(friday, Percent.ofRatio("0.4602")),
                    Dated(friday, Percent.ofRatio("0.02224")),
                    MarginLoanTrend(
                        friday,
                        BigDecimal("16461765"),
                        Percent.ofRatio("0.0027"),
                        Percent.ofRatio("-0.0125"),
                    ),
                    Dated(friday, BigDecimal("-963395")),
                ),
                isDelayed = false,
            )

        val body =
            mvc.perform(get("/trading-trend").param("market", "KR").param("code", "005930"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.latestDate").value("2026-12-04"))
                .andExpect(jsonPath("$.netBuys[1].investor").value("FOREIGNER"))
                .andExpect(jsonPath("$.netBuys[1].latest").value("-2262327"))
                .andExpect(jsonPath("$.netBuys[1].longWindow").value("2500000"))
                .andExpect(jsonPath("$.foreignHolding.value").value("0.4602"))
                .andExpect(jsonPath("$.marginLoan.changeOverShortWindow").value("-0.0125"))
                .andExpect(jsonPath("$.program.value").value("-963395"))
                .andExpect(jsonPath("$.isDelayed").value(false))
                .andReturn()
                .response
                .contentAsString

        assertThat(asked).containsExactly(TradingFixtures.samsung)
        assertConforms(body, "api-trading-trend")
    }

    @Test
    @DisplayName("기록이 없는 종목은 빈 값의 요약을 주고, 국내 종목이 아니면 400을 줌")
    fun emptySummaryAndForeignSymbol() {
        val body =
            mvc.perform(get("/trading-trend").param("market", "KR").param("code", "005930"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.latestDate").doesNotExist())
                .andExpect(jsonPath("$.isDelayed").value(true))
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-trading-trend")

        mvc.perform(get("/trading-trend").param("market", "US").param("code", "NVDA"))
            .andExpect(status().isBadRequest)
    }
}
