import type { ApiLayoutView } from '@renderer/generated/api-layout-view'
import { settingsApi } from '../api/settings'
import { createUserSettingStore } from './userSetting'
import type { DrawerKind } from './drawers'

export type { ApiLayoutView as LayoutView }
export type AreaRatioKey = 'leftColumn' | 'leftChart' | 'rightPrice'

/** 네 영역은 한쪽이 25% 아래로 갈 수 없음. 데몬도 같은 범위로 거부함. */
export const MIN_AREA_PERCENT = 25
export const MAX_AREA_PERCENT = 100 - MIN_AREA_PERCENT
/** 서랍 폭은 작업 영역의 15~50%. */
export const MIN_DRAWER_PERCENT = 15
export const MAX_DRAWER_PERCENT = 50

/** 데몬 기본값과 같음(좌우 6:4 · 왼쪽 7:3 · 오른쪽 4:6 · 서랍 기본 폭). */
export const DEFAULT_LAYOUT_VIEW: ApiLayoutView = {
  leftColumn: 60,
  leftChart: 70,
  rightPrice: 40,
  drawers: { community: 28, watchlist: 30, stockInfo: 32, movers: 25 },
}

export function clampArea(percent: number): number {
  return Math.min(MAX_AREA_PERCENT, Math.max(MIN_AREA_PERCENT, Math.round(percent)))
}

export function clampDrawer(percent: number): number {
  return Math.min(MAX_DRAWER_PERCENT, Math.max(MIN_DRAWER_PERCENT, Math.round(percent)))
}

/**
 * 메인 화면 배치(11.3): 세 구분선 비율과 서랍 폭.
 * 끄는 동안은 화면이 미리보기로 그리고, 놓을 때 한 번만 여기로 들어와 저장됨.
 */
export const useLayoutViewStore = createUserSettingStore<ApiLayoutView>({
  defaultValue: DEFAULT_LAYOUT_VIEW,
  fetch: (client) => settingsApi(client).layoutView(),
  save: (client, view) => settingsApi(client).saveLayoutView(view),
})

export function commitAreaRatio(key: AreaRatioKey, percent: number): Promise<void> {
  return useLayoutViewStore.getState().change({ [key]: clampArea(percent) })
}

export function resetAreaRatio(key: AreaRatioKey): Promise<void> {
  return useLayoutViewStore.getState().change({ [key]: DEFAULT_LAYOUT_VIEW[key] })
}

export function commitDrawerWidth(kind: DrawerKind, percent: number): Promise<void> {
  const { drawers } = useLayoutViewStore.getState().view
  return useLayoutViewStore
    .getState()
    .change({ drawers: { ...drawers, [kind]: clampDrawer(percent) } })
}

export function resetDrawerWidth(kind: DrawerKind): Promise<void> {
  return commitDrawerWidth(kind, DEFAULT_LAYOUT_VIEW.drawers[kind])
}

export function useDrawerWidth(kind: DrawerKind): number {
  return useLayoutViewStore((s) => s.view.drawers[kind])
}
