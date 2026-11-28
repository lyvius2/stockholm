package banghak.stock.core.usecase

import banghak.stock.core.domain.account.ChartView
import banghak.stock.core.domain.account.LayoutView
import banghak.stock.core.domain.account.PanelView
import banghak.stock.core.domain.identity.DeviceId
import banghak.stock.core.domain.identity.UserId

/**
 * 차트 보기 설정(F3)의 조회·저장.
 * 토글과 기간 탭은 사용자 설정이라 동기화 대상임.
 */
interface ChartViewSettingUseCase {
    /** 설정이 없으면 기본값(간단 차트·장중·일봉)을 돌려줌. */
    fun chartView(userId: UserId): ChartView

    fun saveChartView(userId: UserId, deviceId: DeviceId, view: ChartView)
}

/**
 * 평가금액·거래내역 패널 설정(F18·F20)의 조회·저장.
 * 사용자 설정이라 동기화 대상임.
 */
interface PanelViewSettingUseCase {
    /** 설정이 없으면 기본값을 돌려줌. */
    fun panelView(userId: UserId): PanelView

    fun savePanelView(userId: UserId, deviceId: DeviceId, view: PanelView)
}

/**
 * 메인 화면 배치 설정(11.3: 구분선 비율·서랍 폭)의 조회·저장.
 * 사용자 설정이라 동기화 대상임.
 */
interface LayoutViewSettingUseCase {
    /** 설정이 없으면 기본값(좌우 6:4 · 왼쪽 7:3 · 오른쪽 4:6)을 돌려줌. */
    fun layoutView(userId: UserId): LayoutView

    fun saveLayoutView(userId: UserId, deviceId: DeviceId, view: LayoutView)
}
