package banghak.stock.core.domain.account

import banghak.stock.core.domain.error.InvalidValueException

/**
 * 서랍 네 개(11.3).
 * 왼쪽 둘(커뮤니티·관심종목), 오른쪽 둘(종목 정보·급등락).
 */
enum class Drawer(val defaultWidthPercent: Int) {
    COMMUNITY(28),
    WATCHLIST(30),
    STOCK_INFO(32),
    MOVERS(25),
}

/**
 * 메인 화면 배치 중 저장하는 설정(11.3): 세 구분선의 비율과 서랍 폭.
 * 모두 정수 백분율임.
 * 네 영역의 비율은 한쪽이 25% 아래로 내려갈 수 없고, 서랍 폭은 작업 영역의 15~50%임.
 * 서랍의 열림 상태는 저장하지 않음.
 */
data class LayoutView(
    /**
     * 왼쪽 열(차트·주문)의 폭.
     * 기본 60.
     */
    val leftColumnPercent: Int,
    /**
     * 왼쪽 열에서 차트의 높이.
     * 기본 70.
     */
    val leftChartPercent: Int,
    /**
     * 오른쪽 열에서 가격의 높이.
     * 기본 40.
     */
    val rightPricePercent: Int,
    val drawerWidths: Map<Drawer, Int>,
) {
    init {
        requireAreaPercent(leftColumnPercent, "왼쪽 열 폭")
        requireAreaPercent(leftChartPercent, "차트 높이")
        requireAreaPercent(rightPricePercent, "가격 높이")
        Drawer.entries.forEach { drawer ->
            val width = drawerWidths[drawer] ?: throw InvalidValueException("서랍 폭이 없습니다: $drawer")
            if (width !in MIN_DRAWER_PERCENT..MAX_DRAWER_PERCENT)
                throw InvalidValueException(
                    "서랍 폭은 $MIN_DRAWER_PERCENT~$MAX_DRAWER_PERCENT% 사이여야 합니다: $drawer=$width"
                )
        }
    }

    fun widthOf(drawer: Drawer): Int = drawerWidths.getValue(drawer)

    private fun requireAreaPercent(percent: Int, label: String) {
        if (percent !in MIN_AREA_PERCENT..MAX_AREA_PERCENT)
            throw InvalidValueException(
                "${label}의 값은 $MIN_AREA_PERCENT~$MAX_AREA_PERCENT% 사이여야 합니다: $percent"
            )
    }

    companion object {
        const val MIN_AREA_PERCENT = 25
        const val MAX_AREA_PERCENT = 100 - MIN_AREA_PERCENT
        const val MIN_DRAWER_PERCENT = 15
        const val MAX_DRAWER_PERCENT = 50

        /** 좌우 6:4 · 왼쪽 7:3 · 오른쪽 4:6 · 서랍 기본 폭(설계 기본값). */
        val DEFAULT =
            LayoutView(
                leftColumnPercent = 60,
                leftChartPercent = 70,
                rightPricePercent = 40,
                drawerWidths = Drawer.entries.associateWith { it.defaultWidthPercent },
            )
    }
}
