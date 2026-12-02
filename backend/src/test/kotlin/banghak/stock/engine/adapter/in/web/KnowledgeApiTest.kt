package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.knowledge.DocType
import banghak.stock.core.domain.knowledge.DocumentId
import banghak.stock.core.domain.knowledge.KnowledgeHit
import banghak.stock.core.domain.knowledge.SourceGrade
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.usecase.BrowseKnowledgeUseCase
import banghak.stock.engine.adapter.`in`.web.knowledge.KnowledgeController
import banghak.stock.support.web.ApiTestSupport
import banghak.stock.support.web.ApiTestSupport.assertConforms
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/** 지식 조회 API가 세션 사용자로 usecase를 부르고 스키마에 맞는 응답을 돌려줌. */
class KnowledgeApiTest {
    private val calls = mutableListOf<String>()
    private val disclosure = hit("dart_20261201000001", DocType.KR_DISCLOSURE, SourceGrade.S, "")
    private val news =
        hit("news_ab12", DocType.NEWS, SourceGrade.N, "삼성전자가 투자를 늘린다.").copy(url = null)
    private val usecase =
        object : BrowseKnowledgeUseCase {
            override fun recent(
                reader: UserId,
                symbol: Symbol,
                docTypes: Set<DocType>,
                limit: Int,
            ): List<KnowledgeHit> {
                calls += "recent:${reader.value}:$symbol:${docTypes.sorted()}:$limit"
                return listOf(disclosure, news)
            }

            override fun find(
                reader: UserId,
                text: String,
                docTypes: Set<DocType>,
                limit: Int,
            ): List<KnowledgeHit> {
                calls += "find:${reader.value}:$text:${docTypes.sorted()}:$limit"
                return listOf(news)
            }
        }
    private val mvc = ApiTestSupport.mockMvc(KnowledgeController(usecase))

    @Test
    @DisplayName("종목의 최근 자료는 세션 사용자·종목·유형·건수를 그대로 묻고 스키마에 맞음")
    fun recentForSymbol() {
        val body =
            mvc.perform(
                    get("/knowledge/recent")
                        .param("market", "KR")
                        .param("code", "005930")
                        .param("types", "NEWS", "KR_DISCLOSURE")
                        .param("limit", "5")
                )
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.hits[0].docType").value("KR_DISCLOSURE"))
                .andExpect(jsonPath("$.hits[0].grade").value("S"))
                .andExpect(jsonPath("$.hits[1].url").value(null))
                .andReturn()
                .response
                .contentAsString

        assertThat(calls)
            .containsExactly(
                "recent:${TradingFixtures.user.value}:KR:005930:[KR_DISCLOSURE, NEWS]:5"
            )
        assertConforms(body, "api-knowledge-hits")
    }

    @Test
    @DisplayName("검색은 유형과 건수를 주지 않으면 모든 유형·20건으로 묻고, 모르는 유형은 400")
    fun searchDefaultsAndBadType() {
        val body =
            mvc.perform(get("/knowledge/search").param("q", "반도체 투자"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.hits[0].title").value("삼성전자, 반도체 투자를 확대"))
                .andReturn()
                .response
                .contentAsString

        assertThat(calls).containsExactly("find:${TradingFixtures.user.value}:반도체 투자:[]:20")
        assertConforms(body, "api-knowledge-hits")
        mvc.perform(get("/knowledge/search").param("q", "x").param("types", "TWEET"))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.code").value("InvalidValueException"))
    }

    private fun hit(id: String, docType: DocType, grade: SourceGrade, excerpt: String) =
        KnowledgeHit(
            documentId = DocumentId(id),
            docType = docType,
            grade = grade,
            source = "rss",
            title = "삼성전자, 반도체 투자를 확대",
            excerpt = excerpt,
            url = "https://news.example/1",
            publishedAt = TradingFixtures.now,
            firstSeenAt = TradingFixtures.now,
            score = 1.5,
        )
}
