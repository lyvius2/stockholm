package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.account.DisplayCurrency
import banghak.stock.core.domain.account.HistoryTab
import banghak.stock.core.domain.account.PanelView
import banghak.stock.core.domain.account.PortfolioMarketTab
import banghak.stock.core.domain.identity.DeviceId
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.portfolio.PeriodUnit
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.usecase.PanelViewSettingUseCase
import banghak.stock.engine.adapter.`in`.web.session.PanelViewController
import banghak.stock.support.web.ApiTestSupport
import banghak.stock.support.web.ApiTestSupport.assertConforms
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class PanelViewApiTest {
    private val saved = mutableMapOf<UserId, Pair<DeviceId, PanelView>>()
    private val usecase =
        object : PanelViewSettingUseCase {
            override fun panelView(userId: UserId) = saved[userId]?.second ?: PanelView.DEFAULT

            override fun savePanelView(userId: UserId, deviceId: DeviceId, view: PanelView) {
                saved[userId] = deviceId to view
            }
        }
    private val mvc = ApiTestSupport.mockMvc(PanelViewController(usecase))

    @Test
    @DisplayName("기본값은 금액 보임·전체·손익·월별·원화이고, 저장은 세션 사용자·디바이스로 함")
    fun defaultsAndSaves() {
        val body =
            mvc.perform(get("/session/panel-view"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.hideAmounts").value(false))
                .andExpect(jsonPath("$.periodUnit").value("MONTH"))
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-panel-view")

        mvc.perform(
                put("/session/panel-view")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """{"hideAmounts":true,"portfolioMarket":"US","historyTab":"TRADES","periodUnit":"DAY","displayCurrency":"LOCAL"}"""
                    )
            )
            .andExpect(status().isOk)
        assertThat(saved[TradingFixtures.user])
            .isEqualTo(
                TradingFixtures.device to
                    PanelView(
                        true,
                        PortfolioMarketTab.US,
                        HistoryTab.TRADES,
                        PeriodUnit.DAY,
                        DisplayCurrency.LOCAL,
                    )
            )

        mvc.perform(
                put("/session/panel-view")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """{"hideAmounts":true,"portfolioMarket":"EU","historyTab":"TRADES","periodUnit":"DAY","displayCurrency":"LOCAL"}"""
                    )
            )
            .andExpect(status().isBadRequest)
    }
}
