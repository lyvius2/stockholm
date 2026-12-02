package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.pension.PensionHolding
import banghak.stock.core.domain.pension.PensionHoldingsReport
import banghak.stock.core.domain.pension.PensionHoldingsSnapshot
import banghak.stock.core.domain.pension.PensionSource
import banghak.stock.core.usecase.BrowsePensionHoldingsUseCase
import banghak.stock.engine.adapter.`in`.web.pension.PensionController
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

/** 국민연금 분기 보유 API가 전분기 대비 상태를 실어 주고 스키마에 맞음. */
class PensionApiTest {
    private var report: PensionHoldingsReport? = null
    private val usecase =
        object : BrowsePensionHoldingsUseCase {
            override fun quarterly(): PensionHoldingsReport? = report
        }
    private val mvc = ApiTestSupport.mockMvc(PensionController(usecase))

    @Test
    @DisplayName("받은 자료가 없으면 404, 있으면 보유 종목과 전분기 대비·전량 매도 종목을 실어 줌")
    fun quarterlyHoldings() {
        mvc.perform(get("/pension/quarterly")).andExpect(status().isNotFound)

        report =
            PensionHoldingsReport.of(
                snapshot(
                    "q3",
                    "2026-09-30",
                    "2026-11-12",
                    holding("NVIDIA CORP", "67066G104", "500"),
                ),
                snapshot(
                    "q2",
                    "2026-06-30",
                    "2026-08-13",
                    holding("NVIDIA CORP", "67066G104", "400"),
                    holding("SLB LIMITED", "806857108", null),
                ),
            )
        val body =
            mvc.perform(get("/pension/quarterly"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.dataset.asOf").value("2026-09-30"))
                .andExpect(jsonPath("$.previousAsOf").value("2026-06-30"))
                .andExpect(jsonPath("$.totalValuation.amount").value("1000.00"))
                .andExpect(jsonPath("$.holdings[0].status").value("INCREASED"))
                .andExpect(jsonPath("$.holdings[0].sharesChange").value("0.250000"))
                .andExpect(jsonPath("$.soldOut[0].status").value("SOLD_OUT"))
                .andExpect(jsonPath("$.soldOut[0].shares").value(null))
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-pension-quarterly")
    }

    private fun snapshot(
        id: String,
        asOf: String,
        publishedOn: String,
        vararg holdings: PensionHolding,
    ) =
        PensionHoldingsSnapshot(
            PensionDataset(
                PensionSource.EDGAR_13F,
                id,
                LocalDate.parse(asOf),
                LocalDate.parse(publishedOn),
                "13F-HR",
            ),
            holdings.toList(),
            Instant.parse("2026-11-13T00:00:00Z"),
        )

    private fun holding(name: String, cusip: String, shares: String?) =
        PensionHolding(1, name, cusip, shares?.let(::BigDecimal), Money.of("1000", Currency.USD))
}
