import type { ApiChartView } from '@renderer/generated/api-chart-view'
import { settingsApi } from '../api/settings'
import { createUserSettingStore } from './userSetting'

export type { ApiChartView as ChartView }

/** 데몬 기본값과 같음(간단 차트 · 장중 · 일봉). */
export const DEFAULT_CHART_VIEW: ApiChartView = {
  isDetailed: false,
  simpleRange: 'INTRADAY',
  detailedResolution: 'DAY',
}

/** 차트 보기 설정(F3): 자세한 차트 토글과 모드별 마지막 기간 탭. 종목을 바꿔도 유지됨. */
export const useChartViewStore = createUserSettingStore<ApiChartView>({
  defaultValue: DEFAULT_CHART_VIEW,
  fetch: (client) => settingsApi(client).chartView(),
  save: (client, view) => settingsApi(client).saveChartView(view),
})
