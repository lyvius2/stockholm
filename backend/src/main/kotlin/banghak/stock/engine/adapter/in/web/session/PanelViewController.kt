package banghak.stock.engine.adapter.`in`.web.session

import banghak.stock.core.domain.account.DisplayCurrency
import banghak.stock.core.domain.account.HistoryTab
import banghak.stock.core.domain.account.PanelView
import banghak.stock.core.domain.account.PortfolioMarketTab
import banghak.stock.core.domain.account.Principal
import banghak.stock.core.domain.portfolio.PeriodUnit
import banghak.stock.core.usecase.PanelViewSettingUseCase
import banghak.stock.engine.adapter.`in`.web.common.enumOf
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** 조회 응답과 저장 본문이 같은 모양(`api-panel-view`). */
data class PanelViewDto(
    val hideAmounts: Boolean = false,
    val portfolioMarket: String = "",
    val historyTab: String = "",
    val periodUnit: String = "",
    val displayCurrency: String = "",
) {
    fun toDomain() =
        PanelView(
            hideAmounts = hideAmounts,
            portfolioMarket = enumOf<PortfolioMarketTab>(portfolioMarket, "시장 탭"),
            historyTab = enumOf<HistoryTab>(historyTab, "거래내역 탭"),
            periodUnit = enumOf<PeriodUnit>(periodUnit, "기간 단위"),
            displayCurrency = enumOf<DisplayCurrency>(displayCurrency, "표시 통화"),
        )

    companion object {
        fun of(view: PanelView) =
            PanelViewDto(
                view.hideAmounts,
                view.portfolioMarket.name,
                view.historyTab.name,
                view.periodUnit.name,
                view.displayCurrency.name,
            )
    }
}

/**
 * 평가금액·거래내역 패널 설정(F18·F20).
 * 세션 사용자의 것만 읽고 저장함.
 */
@RestController
@RequestMapping("/session")
@Profile(RuntimeProfiles.ENGINE)
class PanelViewController(private val panelViews: PanelViewSettingUseCase) {
    @GetMapping("/panel-view")
    fun panelView(principal: Principal): PanelViewDto =
        PanelViewDto.of(panelViews.panelView(principal.userId))

    @PutMapping("/panel-view")
    fun savePanelView(principal: Principal, @RequestBody request: PanelViewDto): PanelViewDto {
        val view = request.toDomain()
        panelViews.savePanelView(principal.userId, principal.session.deviceId, view)
        return PanelViewDto.of(view)
    }
}
