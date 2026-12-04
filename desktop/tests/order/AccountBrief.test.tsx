import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen } from '@testing-library/react'
import { usePanelViewStore } from '@renderer/data/store/panelView'
import { usePanelsStore } from '@renderer/data/store/panels'
import { AccountBrief } from '@renderer/features/order/AccountBrief'
import { installBridge, ok, status } from '../support/bridge'

const krw = (amount: string) => ({ amount, currency: 'KRW' as const })
const usd = (amount: string) => ({ amount, currency: 'USD' as const })
const market = (name: 'KR' | 'US', purchaseAmount: ReturnType<typeof krw | typeof usd>) => ({
  market: name,
  marketValue: purchaseAmount,
  purchaseAmount,
  profitLoss: { ...purchaseAmount, amount: '0' },
  returnRate: null,
  todayChange: null,
  risers: 0,
  fallers: 0,
  holdings: [],
})
const valuation = {
  byMarket: [market('KR', krw('700000')), market('US', usd('1000.00'))],
  totalMarketValueKrw: krw('2422000'),
  totalProfitLossKrw: krw('-322000'),
  totalReturnRate: '-0.1533',
  fxUsdKrw: null,
  cashBuyingPower: { KRW: krw('3200000'), USD: usd('150.00') },
  isDelayed: false,
  asOf: '2026-12-04T05:00:00Z',
}

describe('3번 영역의 내 계좌 요약', () => {
  let reply: () => ReturnType<typeof ok>

  beforeEach(() => {
    reply = () => ok(valuation)
    usePanelViewStore.getState().reset()
    usePanelsStore.getState().reset()
    installBridge(({ path }) => (path === '/portfolio/valuation' ? reply() : status(404)))
  })

  function renderBrief() {
    render(
      <QueryClientProvider client={new QueryClient()}>
        <AccountBrief />
      </QueryClientProvider>,
    )
    return screen.getByRole('region', { name: '내 계좌' })
  }

  it('평가금액·평가손익은 원화 합계로, 매수금액과 매수 가능 현금은 통화별로 나란히 보임', async () => {
    const brief = renderBrief()
    expect(await screen.findByText('2,422,000원')).toBeDefined()
    expect(brief.textContent).toContain('평가손익-322,000원 (-15.33%)')
    expect(brief.textContent).toContain('매수금액700,000원 · $1,000.00')
    expect(brief.textContent).toContain('매수 가능 현금3,200,000원 · $150.00')
    expect(screen.getByText(/-322,000원/).className).toContain('down')
  })

  it('금액 숨김이면 금액만 가리고 수익률은 그대로 보임', async () => {
    act(() => usePanelViewStore.setState((s) => ({ view: { ...s.view, hideAmounts: true } })))
    const brief = renderBrief()
    expect(await screen.findByText('평가손익')).toBeDefined()
    expect(brief.textContent).toContain('평가금액••••')
    expect(brief.textContent).toContain('평가손익•••• (-15.33%)')
    expect(brief.textContent).toContain('매수금액•••• · ••••')
  })

  it('자세히를 누르면 평가금액 패널이 열리고, 열려 있는 동안에는 자세히가 없음', () => {
    renderBrief()
    fireEvent.click(screen.getByRole('button', { name: '자세히' }))
    expect(usePanelsStore.getState().open).toContain('portfolio')
    expect(screen.queryByRole('button', { name: '자세히' })).toBeNull()
  })

  it('계좌 자산을 받지 못하면 그렇다고 알림', async () => {
    reply = () => status(503, { code: 'BrokerUnavailableException', message: '토스 조회 실패' })
    renderBrief()
    expect(await screen.findByText('계좌 자산을 불러오지 못했습니다')).toBeDefined()
  })
})
