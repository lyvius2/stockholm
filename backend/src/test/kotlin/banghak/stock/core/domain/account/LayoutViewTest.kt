package banghak.stock.core.domain.account

import banghak.stock.core.domain.error.InvalidValueException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class LayoutViewTest {
    @Test
    @DisplayName("네 영역 비율은 25~75, 서랍 폭은 15~50 만 받고 경계값은 허용함")
    fun bounds() {
        val widths = Drawer.entries.associateWith { 15 }
        assertThat(LayoutView(25, 75, 25, widths).leftColumnPercent).isEqualTo(25)
        assertThat(LayoutView(60, 70, 40, widths + (Drawer.MOVERS to 50)).widthOf(Drawer.MOVERS))
            .isEqualTo(50)

        assertThatThrownBy { LayoutView(24, 70, 40, widths) }
            .isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy { LayoutView(60, 76, 40, widths) }
            .isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy { LayoutView(60, 70, 40, widths + (Drawer.MOVERS to 51)) }
            .isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy { LayoutView(60, 70, 40, widths - Drawer.COMMUNITY) }
            .isInstanceOf(InvalidValueException::class.java)
    }

    @Test
    @DisplayName("기본값은 좌우 6:4·왼쪽 7:3·오른쪽 4:6, 서랍은 커뮤니티 28·관심 30·종목 정보 32·급등락 25")
    fun defaults() {
        assertThat(LayoutView.DEFAULT.leftColumnPercent).isEqualTo(60)
        assertThat(LayoutView.DEFAULT.leftChartPercent).isEqualTo(70)
        assertThat(LayoutView.DEFAULT.rightPricePercent).isEqualTo(40)
        assertThat(LayoutView.DEFAULT.drawerWidths)
            .containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    Drawer.COMMUNITY to 28,
                    Drawer.WATCHLIST to 30,
                    Drawer.STOCK_INFO to 32,
                    Drawer.MOVERS to 25,
                )
            )
    }
}
