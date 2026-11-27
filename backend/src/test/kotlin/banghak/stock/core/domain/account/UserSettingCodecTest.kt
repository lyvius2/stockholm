package banghak.stock.core.domain.account

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.portfolio.PeriodUnit
import banghak.stock.core.domain.trading.ChartResolution
import banghak.stock.core.domain.trading.TradingFixtures
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class UserSettingCodecTest {
    @Test
    @DisplayName("직전 종목과 기본 시장은 JSON 으로 적고 같은 값으로 읽음")
    fun roundTrips() {
        val viewed = LastViewedStock(TradingFixtures.nvidia, Instant.parse("2026-10-02T01:02:03Z"))

        val json = UserSettingCodec.lastViewedStock(viewed)

        assertThat(json)
            .isEqualTo("""{"market":"US","code":"NVDA","viewedAt":"2026-10-02T01:02:03Z"}""")
        assertThat(UserSettingCodec.parseLastViewedStock(json)).isEqualTo(viewed)
        assertThat(UserSettingCodec.parseDefaultMarket(UserSettingCodec.defaultMarket(Market.US)))
            .isEqualTo(Market.US)
    }

    @Test
    @DisplayName("배치는 세 비율과 서랍 폭 넷을 JSON 으로 적고 같은 값으로 읽으며, 빠진 서랍은 거부함")
    fun roundTripsLayoutView() {
        val view = LayoutView(55, 65, 45, Drawer.entries.associateWith { 20 })

        val json = UserSettingCodec.layoutView(view)

        assertThat(json)
            .isEqualTo(
                """{"leftColumn":55,"leftChart":65,"rightPrice":45,"drawers":{"COMMUNITY":20,"WATCHLIST":20,"STOCK_INFO":20,"MOVERS":20}}"""
            )
        assertThat(UserSettingCodec.parseLayoutView(json)).isEqualTo(view)
        assertThat(
                UserSettingCodec.parseLayoutView(UserSettingCodec.layoutView(LayoutView.DEFAULT))
            )
            .isEqualTo(LayoutView.DEFAULT)
        assertThatThrownBy {
                UserSettingCodec.parseLayoutView(
                    """{"leftColumn":60,"leftChart":70,"rightPrice":40,"drawers":{"COMMUNITY":28}}"""
                )
            }
            .isInstanceOf(InvalidValueException::class.java)
    }

    @Test
    @DisplayName("차트 보기는 토글·기간 탭·봉 단위를 JSON 으로 적고 같은 값으로 읽음")
    fun roundTripsChartView() {
        val view = ChartView(true, SimpleChartRange.MONTH_3, ChartResolution.MINUTE_10)

        val json = UserSettingCodec.chartView(view)

        assertThat(json)
            .isEqualTo(
                """{"isDetailed":true,"simpleRange":"MONTH_3","detailedResolution":"MINUTE_10"}"""
            )
        assertThat(UserSettingCodec.parseChartView(json)).isEqualTo(view)
        assertThatThrownBy {
                UserSettingCodec.parseChartView(
                    """{"simpleRange":"MONTH_3","detailedResolution":"DAY"}"""
                )
            }
            .isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy {
                UserSettingCodec.parseChartView(
                    """{"isDetailed":false,"simpleRange":"FOREVER","detailedResolution":"DAY"}"""
                )
            }
            .isInstanceOf(InvalidValueException::class.java)
    }

    @Test
    @DisplayName("패널 보기는 다섯 값을 JSON 으로 적고 같은 값으로 읽음")
    fun roundTripsPanelView() {
        val view =
            PanelView(
                true,
                PortfolioMarketTab.KR,
                HistoryTab.ORDERS,
                PeriodUnit.QUARTER,
                DisplayCurrency.LOCAL,
            )
        val json = UserSettingCodec.panelView(view)
        assertThat(UserSettingCodec.parsePanelView(json)).isEqualTo(view)
        assertThat(UserSettingCodec.parsePanelView(UserSettingCodec.panelView(PanelView.DEFAULT)))
            .isEqualTo(PanelView.DEFAULT)
    }

    @Test
    @DisplayName("필드가 빠졌거나 빈 값이면 거부함")
    fun rejectsMalformed() {
        assertThatThrownBy { UserSettingCodec.parseLastViewedStock("""{"market":"KR"}""") }
            .isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy {
                UserSetting(TradingFixtures.user, UserSettingKey.DEFAULT_MARKET, " ", Instant.EPOCH)
            }
            .isInstanceOf(InvalidValueException::class.java)
    }
}
