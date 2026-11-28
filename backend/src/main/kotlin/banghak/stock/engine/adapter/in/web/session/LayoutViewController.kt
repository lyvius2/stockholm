package banghak.stock.engine.adapter.`in`.web.session

import banghak.stock.core.domain.account.Drawer
import banghak.stock.core.domain.account.LayoutView
import banghak.stock.core.domain.account.Principal
import banghak.stock.core.usecase.LayoutViewSettingUseCase
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/**
 * 서랍 폭(%).
 * 키 이름은 화면의 서랍 이름과 같음.
 */
data class DrawerWidthsDto(
    val community: Int = 0,
    val watchlist: Int = 0,
    val stockInfo: Int = 0,
    val movers: Int = 0,
) {
    fun toDomain(): Map<Drawer, Int> =
        mapOf(
            Drawer.COMMUNITY to community,
            Drawer.WATCHLIST to watchlist,
            Drawer.STOCK_INFO to stockInfo,
            Drawer.MOVERS to movers,
        )

    companion object {
        fun of(view: LayoutView) =
            DrawerWidthsDto(
                view.widthOf(Drawer.COMMUNITY),
                view.widthOf(Drawer.WATCHLIST),
                view.widthOf(Drawer.STOCK_INFO),
                view.widthOf(Drawer.MOVERS),
            )
    }
}

/** 조회 응답과 저장 본문이 같은 모양(`api-layout-view`). */
data class LayoutViewDto(
    val leftColumn: Int = 0,
    val leftChart: Int = 0,
    val rightPrice: Int = 0,
    val drawers: DrawerWidthsDto = DrawerWidthsDto(),
) {
    fun toDomain() = LayoutView(leftColumn, leftChart, rightPrice, drawers.toDomain())

    companion object {
        fun of(view: LayoutView) =
            LayoutViewDto(
                view.leftColumnPercent,
                view.leftChartPercent,
                view.rightPricePercent,
                DrawerWidthsDto.of(view),
            )
    }
}

/**
 * 메인 화면 배치 설정(11.3).
 * 세션 사용자의 것만 읽고 저장함.
 */
@RestController
@RequestMapping("/session")
@Profile(RuntimeProfiles.ENGINE)
class LayoutViewController(private val layoutViews: LayoutViewSettingUseCase) {
    @GetMapping("/layout-view")
    fun layoutView(principal: Principal): LayoutViewDto =
        LayoutViewDto.of(layoutViews.layoutView(principal.userId))

    @PutMapping("/layout-view")
    fun saveLayoutView(principal: Principal, @RequestBody request: LayoutViewDto): LayoutViewDto {
        val view = request.toDomain()
        layoutViews.saveLayoutView(principal.userId, principal.session.deviceId, view)
        return LayoutViewDto.of(view)
    }
}
