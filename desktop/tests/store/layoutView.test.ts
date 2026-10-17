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

  it('열린 서랍의 폭 합은 설정의 서랍 폭으로 계산하되, 끄는 동안은 미리보기 폭을 먼저 봄', async () => {
    await commitDrawerWidth('movers', 20)
    await commitDrawerWidth('stockInfo', 40)
    useDrawersStore.getState().openDrawer('movers')
    useDrawersStore.getState().openDrawer('stockInfo')
    const { result, rerender } = renderHook(() => useOpenWidth('right'))
    expect(result.current).toBe(60)

    useDrawersStore.getState().setPreviewWidth('movers', 35)
    rerender()
    expect(result.current).toBe(75)
    useDrawersStore.getState().setPreviewWidth('movers', null)
    rerender()
    expect(result.current).toBe(60)
  })

  it('읽기가 실패하면 그 사실을 남기고, 읽기 전의 변경은 저장하지 않음', async () => {
    useLayoutViewStore.getState().reset()
    installBridge((request) => {
      requests.push(request)
      return status(503, { code: 'X', message: '데몬 오류' })
    })
    requests.length = 0
    await useLayoutViewStore.getState().load()
    expect(useLayoutViewStore.getState().isLoaded).toBe(false)
    expect(useLayoutViewStore.getState().isLoadFailed).toBe(true)
    await commitAreaRatio('leftColumn', 50)
    expect(requests.some((r) => r.method === 'PUT')).toBe(false)
  })
})
