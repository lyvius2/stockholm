package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.account.Drawer
import banghak.stock.core.domain.account.LayoutView
import banghak.stock.core.domain.identity.DeviceId
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.usecase.LayoutViewSettingUseCase
import banghak.stock.engine.adapter.`in`.web.session.LayoutViewController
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

class LayoutViewApiTest {
    private val saved = mutableMapOf<UserId, Pair<DeviceId, LayoutView>>()
    private val usecase =
        object : LayoutViewSettingUseCase {
            override fun layoutView(userId: UserId) = saved[userId]?.second ?: LayoutView.DEFAULT

            override fun saveLayoutView(userId: UserId, deviceId: DeviceId, view: LayoutView) {
                saved[userId] = deviceId to view
            }
        }
    private val mvc = ApiTestSupport.mockMvc(LayoutViewController(usecase))

    @Test
    @DisplayName("기본값은 60·70·40 과 서랍 기본 폭이고, 저장은 세션 사용자·디바이스로 하며 범위 밖은 400")
    fun defaultsAndSaves() {
        val body =
            mvc.perform(get("/session/layout-view"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.leftColumn").value(60))
                .andExpect(jsonPath("$.drawers.stockInfo").value(32))
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-layout-view")

        mvc.perform(
                put("/session/layout-view")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """{"leftColumn":50,"leftChart":60,"rightPrice":50,"drawers":{"community":20,"watchlist":35,"stockInfo":40,"movers":15}}"""
                    )
            )
            .andExpect(status().isOk)
        assertThat(saved[TradingFixtures.user])
            .isEqualTo(
                TradingFixtures.device to
                    LayoutView(
                        50,
                        60,
                        50,
                        mapOf(
                            Drawer.COMMUNITY to 20,
                            Drawer.WATCHLIST to 35,
                            Drawer.STOCK_INFO to 40,
                            Drawer.MOVERS to 15,
                        ),
                    )
            )

        mvc.perform(
                put("/session/layout-view")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """{"leftColumn":80,"leftChart":60,"rightPrice":50,"drawers":{"community":20,"watchlist":35,"stockInfo":40,"movers":15}}"""
                    )
            )
            .andExpect(status().isBadRequest)
    }
}
