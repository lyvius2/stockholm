package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.knowledge.DocType
import banghak.stock.core.domain.knowledge.DocumentId
import banghak.stock.core.domain.knowledge.KnowledgeHit
import banghak.stock.core.domain.knowledge.SourceGrade
import banghak.stock.core.domain.knowledge.SymbolNews
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.usecase.BrowseSymbolNewsUseCase
import banghak.stock.engine.adapter.`in`.web.knowledge.NewsController
import banghak.stock.support.web.ApiTestSupport
import banghak.stock.support.web.ApiTestSupport.assertConforms
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/** 종목 뉴스 API가 세션 사용자·종목·건수를 그대로 묻고 스키마에 맞는 응답을 돌려줌. */
class NewsApiTest {
    private val calls = mutableListOf<Triple<UserId, Symbol, Int>>()
    private val at = Instant.parse("2026-12-02T01:00:00Z")
    private val usecase =
        object : BrowseSymbolNewsUseCase {
            override fun news(reader: UserId, symbol: Symbol, limit: Int): SymbolNews {
                calls += Triple(reader, symbol, limit)
                return SymbolNews(
                    listOf(
                        KnowledgeHit(
                            DocumentId("news_ab12"),
                            DocType.NEWS,
                            SourceGrade.N,
                            "google-news",
                            "삼성전자 실적 - 한국경제",
                            "",
                            "https://news.example/1",
                            at,
                            at,
                            0.0,
                        )
                    ),
                    isDelayed = true,
                )
            }
        }
    private val mvc = ApiTestSupport.mockMvc(NewsController(usecase))

    @Test
    @DisplayName("종목 뉴스는 기사 목록과 지연 여부를 실어 주고, 건수를 주지 않으면 30건을 물음")
    fun listsSymbolNews() {
        val body =
            mvc.perform(get("/news").param("market", "KR").param("code", "005930"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.hits[0].source").value("google-news"))
                .andExpect(jsonPath("$.isDelayed").value(true))
                .andReturn()
                .response
                .contentAsString

        assertThat(calls).containsExactly(Triple(TradingFixtures.user, TradingFixtures.samsung, 30))
        assertConforms(body, "api-symbol-news")
    }
}
