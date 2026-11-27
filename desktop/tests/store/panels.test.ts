import { usePanelsStore } from '@renderer/data/store/panels'

describe('usePanelsStore', () => {
  beforeEach(() => usePanelsStore.getState().reset())

  it('두 패널은 나란히 열려 서로를 닫지 않고, Esc 는 나중에 연 것부터 닫음', () => {
    const store = usePanelsStore.getState()
    store.toggle('portfolio')
    store.toggle('history')
    expect(usePanelsStore.getState().open).toEqual(['portfolio', 'history'])

    expect(store.closeTopmost()).toBe(true)
    expect(usePanelsStore.getState().open).toEqual(['portfolio'])
    store.toggle('portfolio')
    expect(usePanelsStore.getState().open).toEqual([])
    expect(store.closeTopmost()).toBe(false)
  })
})
