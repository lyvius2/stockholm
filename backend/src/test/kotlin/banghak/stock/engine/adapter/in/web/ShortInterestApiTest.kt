package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.ShortInterestReport
import banghak.stock.core.domain.market.ShortInterestSummary
import banghak.stock.core.domain.market.ShortInterestView
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.usecase.BrowseShortInterestUseCase
import banghak.stock.engine.adapter.`in`.web.market.ShortInterestController
import banghak.stock.support.web.ApiTestSupport
import banghak.stock.support.web.ApiTestSupport.assertConforms
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/** 공매도 잔고 API가 종목을 그대로 묻고 스키마에 맞는 응답을 돌려줌. */
class ShortInterestApiTest {
    private val november = LocalDate.of(2026, 11, 13)
    private var answer: () -> ShortInterestView = {
        ShortInterestView(ShortInterestSummary(null, null, null, null, null), isDelayed = false)
    }
    private val usecase =
        object : BrowseShortInterestUseCase {
            override fun shortInterest(symbol: Symbol): ShortInterestView {
                if (symbol.market != Market.US)
                    throw InvalidValueException("공매도 잔고는 미국 종목만 볼 수 있습니다")
                return answer()
            }
        }
    private val mvc = ApiTestSupport.mockMvc(ShortInterestController(usecase))

    @Test
    @DisplayName("공매도 잔고 요약은 수량과 비율을 문자열로 싣고 기준일을 붙임")
    fun returnsSummary() {
        answer = {
            ShortInterestView(
                ShortInterestSummary(
                    ShortInterestReport(
                        november,
                        BigDecimal("305326286"),
                        BigDecimal("312384862"),
                        BigDecimal("1.0"),
                    ),
                    november.minusDays(14),
                    Percent.ofRatio("0.0921"),
                    Percent.ofRatio("0.0132"),
                    LocalDate.of(2026, 9, 23),
                ),
                isDelayed = true,
            )
        }

        val body =
            mvc.perform(get("/short-interest").param("market", "US").param("code", "NVDA"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.latest.settlementDate").value("2026-11-13"))
                .andExpect(jsonPath("$.latest.shares").value("305326286"))
                .andExpect(jsonPath("$.latest.daysToCover").value("1.0"))
                .andExpect(jsonPath("$.previousDate").value("2026-10-30"))
                .andExpect(jsonPath("$.changeFromPrevious").value("0.0921"))
                .andExpect(jsonPath("$.floatRatio").value("0.0132"))
                .andExpect(jsonPath("$.isDelayed").value(true))
                .andReturn()
                .response
                .contentAsString

        assertConforms(body, "api-short-interest")
    }

    @Test
    @DisplayName("보고가 없는 종목은 빈 값의 요약을 주고, 미국 종목이 아니면 400, 받지 못했으면 503을 줌")
    fun emptySummaryAndFailures() {
        val body =
            mvc.perform(get("/short-interest").param("market", "US").param("code", "NVDA"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.latest").doesNotExist())
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-short-interest")

        mvc.perform(get("/short-interest").param("market", "KR").param("code", "005930"))
            .andExpect(status().isBadRequest)

        answer = { throw MarketDataUnavailableException("공매도 잔고를 불러오지 못했습니다") }
        mvc.perform(get("/short-interest").param("market", "US").param("code", "NVDA"))
            .andExpect(status().isServiceUnavailable)
    }
}
