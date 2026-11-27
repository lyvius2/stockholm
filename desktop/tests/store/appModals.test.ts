import { useAppModalsStore } from '@renderer/data/store/appModals'
import { useOrderUiStore } from '@renderer/data/store/orderUi'

const samsung = { market: 'KR', code: '005930' } as const

describe('모달은 한 번에 하나', () => {
  beforeEach(() => {
    useAppModalsStore.getState().reset()
    useOrderUiStore.getState().reset()
  })

  it('사용자 메뉴 모달을 열면 주문 모달이 닫히고, 주문 모달을 열면 사용자 메뉴 모달이 닫힘', () => {
    expect(useOrderUiStore.getState().open({ kind: 'order', symbol: samsung, side: 'BUY' })).toBe(
      true,
    )
    useAppModalsStore.getState().open('profile')
    expect(useOrderUiStore.getState().active).toBeNull()
    expect(useAppModalsStore.getState().active).toBe('profile')

    useOrderUiStore.getState().open({ kind: 'order', symbol: samsung, side: 'SELL' })
    expect(useAppModalsStore.getState().active).toBeNull()
    expect(useOrderUiStore.getState().active?.kind).toBe('order')

    useAppModalsStore.getState().open('notifications')
    useAppModalsStore.getState().open('admin')
    expect(useAppModalsStore.getState().active).toBe('admin')
  })
})
