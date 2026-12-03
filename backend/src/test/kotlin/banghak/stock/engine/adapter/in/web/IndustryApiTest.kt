package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.market.Industry
import banghak.stock.core.domain.market.IndustryPeer
import banghak.stock.core.domain.market.IndustryStanding
import banghak.stock.core.domain.market.StockIndustry
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.domain.trading.TradingFixtures.krw
import banghak.stock.core.usecase.BrowseIndustryUseCase
import banghak.stock.engine.adapter.`in`.web.knowledge.IndustryController
import banghak.stock.support.web.ApiTestSupport
import banghak.stock.support.web.ApiTestSupport.assertConforms
import java.time.LocalDate
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/** 산업군 API가 순위·수익률·관련 종목을 실어 주고 스키마에 맞음. */
class IndustryApiTest {
    private val usecase =
        object : BrowseIndustryUseCase {
            override fun industry(symbol: Symbol): StockIndustry? =
                if (symbol != TradingFixtures.samsung) null
                else
                    StockIndustry(
                        symbol,
                        IndustryStanding(
                            industry = Industry("26", "전자 부품·컴퓨터·영상·음향·통신장비 제조업"),
                            asOf = LocalDate.of(2026, 12, 2),
                            rank = 1,
                            memberCount = 187,
                            stockReturn = Percent.ofRatio("0.1"),
                            industryReturn = Percent.ofRatio("0.0625"),
                        ),
                        listOf(
                            IndustryPeer(
                                TradingFixtures.samsung,
                                "SK하이닉스",
                                krw("393000000000000"),
                                krw("540000"),
                                null,
                            )
                        ),
                    )
        }
    private val mvc = ApiTestSupport.mockMvc(IndustryController(usecase))

    @Test
    @DisplayName("산업군 이름·순위·종목 수·수익률과 초과 수익률, 관련 종목을 실어 주고, 모르는 값은 null, 산업 분류가 없으면 404")
    fun industryStanding() {
        val body =
            mvc.perform(get("/fundamentals/industry").param("market", "KR").param("code", "005930"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.industryCode").value("26"))
                .andExpect(jsonPath("$.asOf").value("2026-12-02"))
                .andExpect(jsonPath("$.rank").value(1))
                .andExpect(jsonPath("$.memberCount").value(187))
                .andExpect(jsonPath("$.stockReturn").value("0.1"))
                .andExpect(jsonPath("$.excessReturn").value("0.0375"))
                .andExpect(jsonPath("$.peers[0].name").value("SK하이닉스"))
                .andExpect(jsonPath("$.peers[0].marketCap.amount").value("393000000000000"))
                .andExpect(jsonPath("$.peers[0].dayChange").value(null))
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-industry")

        mvc.perform(get("/fundamentals/industry").param("market", "KR").param("code", "000660"))
            .andExpect(status().isNotFound)
    }
}
