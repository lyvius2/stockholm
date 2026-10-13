import type { ApiPanelView } from '@renderer/generated/api-panel-view'
import { settingsApi } from '../api/settings'
import { createUserSettingStore } from './userSetting'

export type { ApiPanelView as PanelView }

/** 데몬 기본값과 같음(금액 보임 · 전체 · 손익 · 월별 · 원화). */
export const DEFAULT_PANEL_VIEW: ApiPanelView = {
  hideAmounts: false,
  portfolioMarket: 'ALL',
  historyTab: 'REALIZED',
  periodUnit: 'MONTH',
  displayCurrency: 'KRW',
}

/** 평가금액(F18)·거래내역(F20) 패널의 저장하는 설정. 금액 숨김은 두 패널이 공유함. */
export const usePanelViewStore = createUserSettingStore<ApiPanelView>({
  defaultValue: DEFAULT_PANEL_VIEW,
  fetch: (client) => settingsApi(client).panelView(),
  save: (client, view) => settingsApi(client).savePanelView(view),
})
