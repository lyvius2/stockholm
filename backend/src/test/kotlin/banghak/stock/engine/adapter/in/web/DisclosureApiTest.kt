package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.DisclosureListing
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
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
    private val original = entry("20261201000001", "유상증자결정              ", "2026-12-01")
    private val correction = entry("20261202000002", "[기재정정]유상증자결정", "2026-12-02")
    private val usecase =
        object : BrowseDisclosuresUseCase {
            override fun recent(symbol: Symbol, limit: Int): List<DisclosureListing> {
                calls += symbol to limit
                return listOf(
                    DisclosureListing(
                        KrDisclosure(
                            correction,
                            DisclosureCategory.BAD,
                            seenAt,
                            original.receiptNo,
                        ),
                        null,
                    ),
                    DisclosureListing(
                        KrDisclosure(original, DisclosureCategory.BAD, seenAt),
                        correction,
                    ),
                )
            }
        }
    private val mvc = ApiTestSupport.mockMvc(DisclosureController(usecase))

    @Test
    @DisplayName("공시 목록은 머리말을 뗀 제목·분류·정정 연결·원문 주소를 실어 주고 스키마에 맞음")
    fun listsDisclosures() {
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
                .andExpect(jsonPath("$.disclosures[1].category").value("BAD"))
                .andExpect(jsonPath("$.disclosures[1].receivedOn").value("2026-12-01"))
                .andExpect(
                    jsonPath("$.disclosures[1].correctedBy.receiptNo").value("20261202000002")
                )
                .andExpect(jsonPath("$.disclosures[1].correctedBy.receivedOn").value("2026-12-02"))
                .andExpect(
                    jsonPath("$.disclosures[1].url")
                        .value("https://dart.fss.or.kr/dsaf001/main.do?rcpNo=20261201000001")
                )
                .andReturn()
                .response
                .contentAsString

        assertThat(calls).containsExactly(TradingFixtures.samsung to 5)
        assertConforms(body, "api-disclosures")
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

    private fun entry(receiptNo: String, reportName: String, receivedOn: String) =
        KrDisclosureEntry(
            receiptNo = receiptNo,
            corpCode = "00126380",
            corpName = "삼성전자",
            symbol = TradingFixtures.samsung,
            reportName = reportName,
            filerName = "삼성전자",
            receivedOn = LocalDate.parse(receivedOn),
            remark = "유",
        )

    companion object {
        private val seenAt = Instant.parse("2026-12-02T01:00:00Z")
    }
}
