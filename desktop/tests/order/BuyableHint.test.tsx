import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import type { ApiOrderTicket } from '@renderer/generated/api-order-ticket'
import { useOrderUiStore } from '@renderer/data/store/orderUi'
import { useStreamStore } from '@renderer/data/stream/store'
import { OrderModal } from '@renderer/features/order/OrderModal'
import { installBridge, ok, status } from '../support/bridge'

const samsung = { market: 'KR', code: '005930' } as const
const ticket: ApiOrderTicket = {
  symbol: samsung,
  buyingPower: { amount: '1000000', currency: 'KRW' },
  sellableQuantity: '0',
  priceLimits: null,
  commissionRate: '0.00015',
}
// 데몬의 계산을 흉내 냄: 가격별로 정해 둔 답만 돌려줌
const BUYABLE: Record<string, string> = { '74300': '13', '50000': '19' }

describe('매수 모달의 최대 매수 가능 수량', () => {
  const asked: string[] = []
  let isDaemonFailing: boolean

  beforeEach(() => {
    asked.length = 0
    isDaemonFailing = false
    useOrderUiStore.getState().reset()
    useStreamStore.getState().reset()
    useStreamStore.getState().setWatched([samsung])
    installBridge(({ path }) => {
      const price = /^\/orders\/ticket\/buyable\?market=KR&code=005930&price=(.+)$/.exec(path)?.[1]
      if (price === undefined) return status(404)
      asked.push(price)
      const quantity = BUYABLE[price]
      return isDaemonFailing || quantity === undefined ? status(503) : ok({ quantity })
    })
    act(() => {
      useStreamStore.getState().setConnection('open')
      useStreamStore.getState().applyMessages([
        {
          type: 'quote',
          symbol: samsung,
          quote: { last: { amount: '74300', currency: 'KRW' }, asOf: '2026-10-06T01:00:00Z' },
        },
      ])
    })
  })

  function renderModal(side: 'BUY' | 'SELL' = 'BUY') {
    render(
      <QueryClientProvider client={new QueryClient()}>
        <OrderModal
          symbol={samsung}
          side={side}
          ticket={ticket}
          onClose={() => undefined}
          onPlaced={() => undefined}
        />
      </QueryClientProvider>,
    )
  }

  it('가격을 비우면 현재가로 물어 매수 가능 금액 옆에 최대 수량을 보이고, 누르면 수량 칸에 채움', async () => {
    renderModal()
    const fill = await screen.findByRole('button', { name: '최대 13주' })
    expect(screen.getByText(/매수 가능 1,000,000원/)).toBeDefined()
    expect(asked).toEqual(['74300'])

    fireEvent.click(fill)
    expect((screen.getByLabelText('수량 (주)') as HTMLInputElement).value).toBe('13')
  })

  it('지정가를 입력하면 입력이 멈춘 뒤 그 가격으로 한 번만 다시 물음', async () => {
    renderModal()
    await screen.findByRole('button', { name: '최대 13주' })
    const price = screen.getByLabelText('지정가 (KRW)')
    fireEvent.change(price, { target: { value: '5' } })
    fireEvent.change(price, { target: { value: '50000' } })

    expect(await screen.findByRole('button', { name: '최대 19주' })).toBeDefined()
    expect(asked).toEqual(['74300', '50000'])
  })

  it('데몬이 계산하지 못하면 매수 가능 금액만 보임', async () => {
    isDaemonFailing = true
    renderModal()
    await waitFor(() => expect(asked).toEqual(['74300']))
    expect(screen.getByText(/매수 가능 1,000,000원/)).toBeDefined()
    expect(screen.queryByRole('button', { name: /^최대/ })).toBeNull()
  })

  it('매도 모달에는 최대 매수 수량을 묻지 않음', () => {
    renderModal('SELL')
    expect(asked).toEqual([])
    expect(screen.getByText('매도 가능 0주')).toBeDefined()
  })
})
