import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import type { ApiRequest } from '../../src/preload/bridge'
import { usePanelViewStore } from '@renderer/data/store/panelView'
import { usePanelsStore } from '@renderer/data/store/panels'
import { PortfolioPanel } from '@renderer/features/portfolio/PortfolioPanel'
import { installBridge, ok, status } from '../support/bridge'

const samsung = { market: 'KR', code: '005930' } as const
const nvidia = { market: 'US', code: 'NVDA' } as const
const krw = (amount: string) => ({ amount, currency: 'KRW' as const })
const usd = (amount: string) => ({ amount, currency: 'USD' as const })

const valuation = {
  byMarket: [
    {
      market: 'KR',
      marketValue: krw('742000'),
      purchaseAmount: krw('700000'),
      profitLoss: krw('42000'),
      returnRate: '0.06',
      todayChange: krw('-1500'),
      risers: 1,
      fallers: 2,
      holdings: [
        {
          symbol: samsung,
          quantity: '10',
          lastPrice: krw('74200'),
          purchaseAmount: krw('700000'),
          marketValue: krw('742000'),
          profitLoss: krw('42000'),
          previousClose: krw('74350'),
          todayChange: krw('-1500'),
        },
      ],
    },
    {
      market: 'US',
      marketValue: usd('1200.00'),
      purchaseAmount: usd('1000.00'),
      profitLoss: usd('200.00'),
      returnRate: '0.2',
      todayChange: null,
      risers: 1,
      fallers: 0,
      holdings: [
        {
          symbol: nvidia,
          quantity: '10',
          lastPrice: usd('120.00'),
          purchaseAmount: usd('1000.00'),
          marketValue: usd('1200.00'),
          profitLoss: usd('200.00'),
          previousClose: null,
          todayChange: null,
        },
      ],
    },
  ],
  totalMarketValueKrw: krw('2422000'),
  totalProfitLossKrw: krw('322000'),
  totalReturnRate: '0.1533',
  fxUsdKrw: { from: 'USD', to: 'KRW', rate: '1400', asOf: '2026-10-13T01:00:00Z' },
  cashBuyingPower: { KRW: krw('1000000'), USD: usd('50.25') },
  isDelayed: false,
  asOf: '2026-10-13T01:00:00Z',
}

describe('PortfolioPanel', () => {
  const requests: ApiRequest[] = []

  beforeEach(() => {
    requests.length = 0
    usePanelsStore.getState().reset()
    usePanelsStore.getState().openPanel('portfolio')
    usePanelViewStore.getState().reset()
    installBridge((request) => {
      requests.push(request)
      if (request.path === '/portfolio/valuation') return ok(valuation)
      if (request.path === '/session/panel-view' && request.method === 'GET')
        return ok({
          hideAmounts: false,
          portfolioMarket: 'ALL',
          historyTab: 'REALIZED',
          periodUnit: 'MONTH',
          displayCurrency: 'KRW',
        })
      if (request.path === '/session/panel-view' && request.method === 'PUT')
        return ok(request.body)
      return status(404)
    })
  })

  function renderPanel() {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return render(
      <QueryClientProvider client={client}>
        <PortfolioPanel />
      </QueryClientProvider>,
    )
  }

  it('전체 탭은 원화 합계·손익·수익률을, 미국 탭은 달러 값을 보이고 매수 가능·외화 예수금을 표시함', async () => {
    await act(() => usePanelViewStore.getState().load())
    renderPanel()
    expect((await screen.findByLabelText('평가금액')).textContent).toBe('2,422,000원')
    expect(screen.getByLabelText('평가손익').textContent).toContain('▲ 322,000원')
    expect(screen.getByLabelText('평가손익').textContent).toContain('+15.33%')
    expect(screen.getByText('1,000,000원')).toBeDefined()
    expect(screen.getByText('$50.25')).toBeDefined()
    // 미국 보유가 있으면 전체 탭의 매수금액·일간 손익은 국내 값을 전체처럼 보이지 않고 비움
    expect(screen.queryByText('700,000원')).toBeNull()

    fireEvent.click(screen.getByRole('tab', { name: '국내' }))
    expect(screen.getByText('700,000원')).toBeDefined()
    fireEvent.click(screen.getByRole('tab', { name: '미국' }))
    expect(screen.getByLabelText('평가금액').textContent).toBe('$1,200.00')
    expect(screen.getByLabelText('평가손익').textContent).toContain('+20.00%')
    await waitFor(() =>
      expect(
        requests.filter((r) => r.method === 'PUT' && r.path === '/session/panel-view').at(-1)?.body,
      ).toEqual(expect.objectContaining({ portfolioMarket: 'US' })),
    )
  })

  it('금액 숨김을 켜면 금액은 가려지고 수익률은 남으며, 오늘 요약을 펼칠 수 있음', async () => {
    await act(() => usePanelViewStore.getState().load())
    renderPanel()
    await screen.findByLabelText('평가금액')
    fireEvent.click(screen.getByLabelText('금액 숨김'))
    expect(screen.getByLabelText('평가금액').textContent).toBe('••••')
    expect(screen.getByLabelText('평가손익').textContent).toContain('+15.33%')
    expect(screen.getByLabelText('평가손익').textContent).not.toContain('322,000')

    fireEvent.click(screen.getByRole('button', { name: /오늘 내 주식은/ }))
    expect(screen.getByLabelText('오늘 요약').textContent).toContain('오른 종목 2 · 내린 종목 2')
    expect(screen.getByRole('button', { name: '닫기' })).toBeDefined()
  })

  it('토스 키가 없어 거부되면 등록 안내를 보임', async () => {
    installBridge(({ path }) =>
      path === '/portfolio/valuation'
        ? status(428, { code: 'ConsentRequiredException', message: '키 없음' })
        : status(404),
    )
    renderPanel()
    expect((await screen.findByText('본인 토스 키를 등록해야 합니다')).textContent).toBeDefined()
  })
})
