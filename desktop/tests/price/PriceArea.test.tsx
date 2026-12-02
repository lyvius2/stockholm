import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen } from '@testing-library/react'
import { useDrawersStore } from '@renderer/data/store/drawers'
import { useStockStore } from '@renderer/data/store/stock'
import { useStreamStore } from '@renderer/data/stream/store'
import { PriceArea } from '@renderer/features/price/PriceArea'
import { installBridge, ok, status } from '../support/bridge'

const samsung = { market: 'KR', code: '005930' } as const
const krw = (amount: string) => ({ amount, currency: 'KRW' as const })

const summary = {
  symbol: samsung,
  tradingDay: '2026-12-01',
  open: krw('75000'),
  high: krw('75500'),
  low: krw('74000'),
  close: krw('74500'),
  volume: '1234567',
  previousClose: krw('75000'),
  change: { amount: krw('-500'), rate: '-0.006667' },
  isDelayed: false,
}
const flags = {
  isInvestmentWarning: true,
  isInvestmentRisk: false,
  isOverheated: false,
  isLiquidationTrading: false,
  isViStatic: false,
  isViDynamic: false,
  hasUnknownWarning: false,
  isTradingHalted: false,
  isAdministrative: false,
  asOf: '2026-12-01T01:00:00Z',
}

function levels(count: number, step: number) {
  return Array.from({ length: count }, (_, index) => ({
    price: krw(String(74300 + (index + 1) * step)),
    quantity: String((index + 1) * 10),
  }))
}

describe('PriceArea', () => {
  let failing: Set<string>

  beforeEach(() => {
    failing = new Set()
    useStockStore.getState().reset()
    useDrawersStore.getState().reset()
    useStreamStore.getState().reset()
    useStreamStore.getState().setWatched([samsung])
    installBridge(({ path }) => {
      if (failing.has(path)) return status(503)
      if (path === '/market/day-summary?market=KR&code=005930') return ok(summary)
      if (path === '/stocks/KR/005930/flags') return ok(flags)
      if (path.startsWith('/orders/ticket'))
        return ok({
          symbol: samsung,
          buyingPower: krw('0'),
          sellableQuantity: '0',
          commissionRate: null,
          priceLimits: { upper: krw('97500'), lower: krw('52500') },
        })
      return status(404)
    })
  })

  function renderArea() {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return render(
      <QueryClientProvider client={client}>
        <PriceArea />
      </QueryClientProvider>,
    )
  }

  function streamQuote(change: unknown) {
    act(() => {
      useStreamStore.getState().setConnection('open')
      useStreamStore.getState().applyMessages([
        { type: 'feedState', feedState: { isLive: true, unavailableSymbols: [] } },
        {
          type: 'quote',
          symbol: samsung,
          quote: { last: krw('74300'), asOf: '2026-12-01T01:00:00Z', ...(change as object) },
        },
        {
          type: 'orderBook',
          symbol: samsung,
          orderBook: { asOf: '2026-12-01T01:00:00Z', asks: levels(7, 100), bids: levels(7, -100) },
        },
      ])
    })
  }

  it('종목이 없으면 안내만, 종목이 있으면 스트림의 현재가와 호가 5단을 잔량 막대와 함께 보이고 끊기면 지연 칩', () => {
    renderArea()
    expect(screen.getByText('종목을 고르면 현재가와 호가가 보입니다')).toBeDefined()

    act(() => useStockStore.getState().select(samsung))
    streamQuote({})

    expect(screen.getByLabelText('현재가').textContent).toBe('74,300원')
    const rows = screen.getAllByRole('row')
    expect(rows).toHaveLength(10)
    // 매도는 높은 가격이 위, 매수는 높은 가격이 위
    expect(rows[0]?.textContent).toBe('74,80050')
    expect(rows[4]?.textContent).toBe('74,40010')
    expect(rows[5]?.textContent).toBe('74,20010')
    // 잔량 막대는 보이는 호가 중 가장 큰 잔량을 100%로 함
    expect(rows[0]?.querySelector<HTMLElement>('.qty-bar')?.style.width).toBe('100%')
    expect(rows[4]?.querySelector<HTMLElement>('.qty-bar')?.style.width).toBe('20%')
    expect(screen.queryByText('지연')).toBeNull()

    act(() =>
      useStreamStore
        .getState()
        .applyMessages([
          { type: 'feedState', feedState: { isLive: false, unavailableSymbols: [] } },
        ]),
    )
    expect(screen.getByText('지연')).toBeDefined()
  })

  it('하루 요약·상하한가·종목 경고를 보이고, 등락은 체결에 실려 온 값이 없으면 가장 최근 거래일의 값을 보임', async () => {
    useStockStore.getState().select(samsung)
    renderArea()
    streamQuote({})

    const day = await screen.findByLabelText('하루 요약')
    await screen.findByText('12-01 거래일 기준')
    expect(day.textContent).toContain('시가75,000')
    expect(day.textContent).toContain('고가75,500')
    expect(day.textContent).toContain('저가74,000')
    expect(day.textContent).toContain('전일75,000')
    expect(day.textContent).toContain('거래량1,234,567')
    await screen.findByText('97,500')
    expect(day.textContent).toContain('상한97,500')
    expect(day.textContent).toContain('하한52,500')
    expect(await screen.findByText('투자경고')).toBeDefined()
    expect(screen.getByLabelText('전일 대비').textContent).toBe('▼ 500 (-0.67%)')
    expect(screen.getByLabelText('전일 대비').className).toContain('down')

    streamQuote({ change: { amount: krw('1200'), rate: '0.016' } })
    expect(screen.getByLabelText('전일 대비').textContent).toBe('▲ 1,200 (+1.60%)')
    expect(screen.getByLabelText('전일 대비').className).toContain('up')
  })

  it('하루 요약이나 종목 경고를 받지 못하면 그 사실을 알리고 현재가와 호가는 그대로 보임', async () => {
    failing.add('/market/day-summary?market=KR&code=005930')
    failing.add('/stocks/KR/005930/flags')
    useStockStore.getState().select(samsung)
    renderArea()
    streamQuote({})

    expect(await screen.findByText('시가·고가·저가를 불러오지 못했습니다')).toBeDefined()
    expect(await screen.findByText('확인 필요')).toBeDefined()
    expect(screen.getByLabelText('현재가').textContent).toBe('74,300원')
    expect(screen.queryByLabelText('전일 대비')).toBeNull()
  })

  it('ⓘ 정보 버튼은 종목 정보 서랍을 여닫고 열린 동안 눌린 상태로 보임', () => {
    useStockStore.getState().select(samsung)
    renderArea()
    const button = screen.getByRole('button', { name: 'ⓘ 정보' })
    expect(button.getAttribute('aria-pressed')).toBe('false')

    fireEvent.click(button)
    expect(useDrawersStore.getState().open).toEqual(['stockInfo'])
    expect(button.getAttribute('aria-pressed')).toBe('true')

    fireEvent.click(button)
    expect(useDrawersStore.getState().open).toEqual([])
  })
})
