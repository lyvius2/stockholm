import type { ApiRequest } from '../../src/preload/bridge'
import type { ApiLayoutView } from '@renderer/generated/api-layout-view'
import {
  DEFAULT_LAYOUT_VIEW,
  commitAreaRatio,
  commitDrawerWidth,
  resetAreaRatio,
  resetDrawerWidth,
  useLayoutViewStore,
} from '@renderer/data/store/layoutView'
import { useDrawersStore, useOpenWidth } from '@renderer/data/store/drawers'
import { renderHook } from '@testing-library/react'
import { installBridge, ok, status } from '../support/bridge'

describe('useLayoutViewStore', () => {
  const requests: ApiRequest[] = []

  beforeEach(async () => {
    requests.length = 0
    useLayoutViewStore.getState().reset()
    useDrawersStore.getState().reset()
    installBridge((request) => {
      requests.push(request)
      if (request.path !== '/session/layout-view') return status(404)
      return ok(request.method === 'GET' ? DEFAULT_LAYOUT_VIEW : request.body)
    })
    await useLayoutViewStore.getState().load()
  })

  it('비율은 25~75, 서랍 폭은 15~50 으로 잘려 전체 설정으로 저장되고, 복원은 기본값', async () => {
    await commitAreaRatio('leftColumn', 90)
    await commitDrawerWidth('movers', 3)
    const view = useLayoutViewStore.getState().view
    expect(view.leftColumn).toBe(75)
    expect(view.drawers.movers).toBe(15)
    const put = requests.filter((r) => r.method === 'PUT').at(-1)?.body as ApiLayoutView
    expect(put).toEqual({
      ...DEFAULT_LAYOUT_VIEW,
      leftColumn: 75,
      drawers: { ...DEFAULT_LAYOUT_VIEW.drawers, movers: 15 },
    })

    await resetAreaRatio('leftColumn')
    await resetDrawerWidth('movers')
    expect(useLayoutViewStore.getState().view).toEqual(DEFAULT_LAYOUT_VIEW)
  })

  it('열린 서랍의 폭 합은 설정의 서랍 폭으로 계산함', async () => {
    await commitDrawerWidth('movers', 20)
    await commitDrawerWidth('stockInfo', 40)
    useDrawersStore.getState().openDrawer('movers')
    useDrawersStore.getState().openDrawer('stockInfo')
    const { result } = renderHook(() => useOpenWidth('right'))
    expect(result.current).toBe(60)
  })
})
