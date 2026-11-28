package banghak.stock.core.domain.account

import banghak.stock.core.domain.portfolio.PeriodUnit

/** 평가금액 패널의 시장 탭. */
enum class PortfolioMarketTab {
    ALL,
    KR,
    US,
}

/** 거래내역 패널의 탭. */
enum class HistoryTab {
    REALIZED,
    ORDERS,
    TRADES,
}

/** 미국 종목의 금액을 외화 그대로 표시할지 원화로 표시할지. */
enum class DisplayCurrency {
    LOCAL,
    KRW,
}

/**
 * 평가금액(F18)·거래내역(F20) 패널에서 저장하는 설정.
 * 금액 숨김은 두 패널이 공유함.
 * 열림 상태와 날짜 범위는 저장하지 않음.
 */
data class PanelView(
    val hideAmounts: Boolean,
    val portfolioMarket: PortfolioMarketTab,
    val historyTab: HistoryTab,
    val periodUnit: PeriodUnit,
    val displayCurrency: DisplayCurrency,
) {
    companion object {
        /** 금액 숨김 끔 · 전체 · 손익 탭 · 월별 · 원화(설계 기본값). */
        val DEFAULT =
            PanelView(
                hideAmounts = false,
                portfolioMarket = PortfolioMarketTab.ALL,
                historyTab = HistoryTab.REALIZED,
                periodUnit = PeriodUnit.MONTH,
                displayCurrency = DisplayCurrency.KRW,
            )
    }
}
