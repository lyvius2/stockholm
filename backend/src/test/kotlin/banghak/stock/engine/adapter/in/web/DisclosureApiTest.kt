package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.DisclosureCorrection
import banghak.stock.core.domain.knowledge.DisclosureItem
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.usecase.BrowseDisclosuresUseCase
import banghak.stock.engine.adapter.`in`.web.knowledge.DisclosureController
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

/** 공시 목록 API가 종목과 건수를 그대로 묻고 스키마에 맞는 응답을 돌려줌. */
class DisclosureApiTest {
    private val calls = mutableListOf<Pair<Symbol, Int>>()
    private val nvidia = Symbol(Market.US, "NVDA")
    private val domestic =
        listOf(
            item("20261202000002", "2026-12-02").copy(isCorrection = true),
            item("20261201000001", "2026-12-01")
                .copy(
                    correctedBy =
                        DisclosureCorrection("20261202000002", LocalDate.parse("2026-12-02"))
                ),
        )
    private val american =
        listOf(
            DisclosureItem(
                id = "0001045810-26-000101",
                title = "8-K 수시 보고(실적 발표)",
                category = DisclosureCategory.FINANCIAL,
                receivedOn = LocalDate.parse("2026-12-02"),
                firstSeenAt = null,
                acceptedAt = seenAt,
                isCorrection = false,
                correctedBy = null,
                url = "https://www.sec.gov/Archives/edgar/data/1045810/000104581026000101/doc.htm",
            )
        )
    private val usecase =
        object : BrowseDisclosuresUseCase {
            override fun recent(symbol: Symbol, limit: Int): List<DisclosureItem> {
                calls += symbol to limit
                if (symbol.code == "FAIL") throw DisclosureUnavailableException("SEC 장애")
                return if (symbol == nvidia) american else domestic
            }
        }
    private val mvc = ApiTestSupport.mockMvc(DisclosureController(usecase))

    @Test
    @DisplayName("국내 공시는 제목·분류·감지 시각·정정 연결·원문 주소를 실어 주고 스키마에 맞음")
    fun listsDomesticDisclosures() {
        val body =
            mvc.perform(
                    get("/disclosures")
                        .param("market", "KR")
                        .param("code", "005930")
                        .param("limit", "5")
                )
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.disclosures[0].title").value("유상증자결정"))
                .andExpect(jsonPath("$.disclosures[0].isCorrection").value(true))
                .andExpect(jsonPath("$.disclosures[0].correctedBy").value(null))
                .andExpect(jsonPath("$.disclosures[0].acceptedAt").value(null))
                .andExpect(jsonPath("$.disclosures[1].category").value("BAD"))
                .andExpect(jsonPath("$.disclosures[1].receivedOn").value("2026-12-01"))
                .andExpect(
                    jsonPath("$.disclosures[1].correctedBy.receiptNo").value("20261202000002")
                )
                .andExpect(jsonPath("$.disclosures[1].correctedBy.receivedOn").value("2026-12-02"))
                .andReturn()
                .response
                .contentAsString

        assertThat(calls).containsExactly(TradingFixtures.samsung to 5)
        assertConforms(body, "api-disclosures")
    }

    @Test
    @DisplayName("미국 서류는 감지 시각 대신 접수 시각을 실어 주고 스키마에 맞으며, 받지 못하면 503")
    fun listsAmericanFilings() {
        val body =
            mvc.perform(get("/disclosures").param("market", "US").param("code", "NVDA"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.disclosures[0].receiptNo").value("0001045810-26-000101"))
                .andExpect(jsonPath("$.disclosures[0].firstSeenAt").value(null))
                .andExpect(jsonPath("$.disclosures[0].acceptedAt").value("2026-12-02T01:00:00Z"))
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-disclosures")

        mvc.perform(get("/disclosures").param("market", "US").param("code", "FAIL"))
            .andExpect(status().isServiceUnavailable)
    }

    @Test
    @DisplayName("건수를 주지 않으면 50건을 묻고, 모르는 시장은 400")
    fun defaultsAndBadMarket() {
        mvc.perform(get("/disclosures").param("market", "KR").param("code", "005930"))
            .andExpect(status().isOk)
        assertThat(calls.single().second).isEqualTo(50)

        mvc.perform(get("/disclosures").param("market", "JP").param("code", "7203"))
            .andExpect(status().isBadRequest)
    }

    private fun item(id: String, receivedOn: String) =
        DisclosureItem(
            id = id,
            title = "유상증자결정",
            category = DisclosureCategory.BAD,
            receivedOn = LocalDate.parse(receivedOn),
            firstSeenAt = seenAt,
            acceptedAt = null,
            isCorrection = false,
            correctedBy = null,
            url = "https://dart.fss.or.kr/dsaf001/main.do?rcpNo=$id",
        )

    companion object {
        private val seenAt = Instant.parse("2026-12-02T01:00:00Z")
    }
}
