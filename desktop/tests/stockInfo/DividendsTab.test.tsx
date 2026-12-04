import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { DividendsTab } from '@renderer/features/stockInfo/DividendsTab'
import { installBridge, ok, status } from '../support/bridge'

const samsung = { market: 'KR', code: '005930' } as const

function payment(recordDate: string, overrides: Record<string, unknown> = {}) {
  return {
    recordDate,
    exDate: null,
    payableOn: null,
    perShare: { amount: '1444', currency: 'KRW' },
    kind: 'YEAR_END',
    trailingYield: '0.026512',
    url: `https://dart.fss.or.kr/dsaf001/main.do?rcpNo=${recordDate.replaceAll('-', '')}800001`,
    ...overrides,
  }
}

const quarterly = payment('2026-09-30', {
  payableOn: '2026-11-27',
  perShare: { amount: '361', currency: 'KRW' },
  kind: 'QUARTERLY',
})

function dividends(overrides: Record<string, unknown> = {}) {
  return {
    symbol: samsung,
    checkedAt: '2026-12-03T00:00:00Z',
    paymentsPerYear: 4,
    recordMonths: [3, 6, 9, 12],
    latest: quarterly,
    averageAnnualYield: '0.0213',
    yieldTrend: [
      { day: '2026-11-19', trailingYield: '0.0251' },
      { day: '2026-11-26', trailingYield: '0.0249' },
      { day: '2026-12-03', trailingYield: '0.0265' },
    ],
    upcoming: null,
    payments: [quarterly, payment('2025-12-31', { trailingYield: null })],
    ...overrides,
  }
}

describe('DividendsTab', () => {
  let response: () => ReturnType<typeof ok>

  beforeEach(() => {
    response = () => ok(dividends())
    installBridge(({ path }) =>
      path === '/fundamentals/dividends?market=KR&code=005930' ? response() : status(404),
    )
  })

  function renderTab(symbol: { market: 'KR' | 'US'; code: string } = samsung) {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return render(
      <QueryClientProvider client={client}>
        <DividendsTab symbol={symbol} />
      </QueryClientProvider>,
    )
  }

  it('요약 세 칸에 주기·직전 배당금·평균 수익률을 보이고 내역은 배당기준일 기준으로 적음', async () => {
    renderTab()
    const table = await screen.findByRole('table', { name: '배당 내역' })
    const rows = within(table).getAllByRole('row')
    expect(rows[0]?.textContent).toBe('배당기준일지급일1주당 배당금배당수익률')
    expect(rows[1]?.textContent).toBe('2026-09-30 분기2026-11-27361원2.65%')
    // 결산배당은 지급일이 공시에 없고, 종가를 모르면 수익률을 비움
    expect(rows[2]?.textContent).toBe('2025-12-31 결산미정1,444원—')
    const summary = screen.getByLabelText('배당 요약').textContent
    expect(summary).toContain('분기')
    expect(summary).toContain('기준일 3·6·9·12월')
    expect(summary).toContain('361원')
    expect(summary).toContain('2026-09-30 · 분기')
    expect(summary).toContain('2.13%')
    expect(screen.getByRole('img', { name: '배당수익률 최근 1년 추이' })).toBeDefined()
    expect(screen.getByText('2.65%', { selector: 'figcaption span' })).toBeDefined()
    expect(screen.queryByLabelText('다음 배당')).toBeNull()
  })

  it('다음 배당이 있으면 기준일·지급일·금액을 보이고, 배당기준일을 누르면 공시 원문을 엶', async () => {
    response = () => ok(dividends({ upcoming: payment('2026-12-31') }))
    const open = vi.spyOn(window, 'open').mockReturnValue(null)
    renderTab()
    const upcoming = await screen.findByLabelText('다음 배당')
    expect(upcoming.textContent).toContain('기준일 2026-12-31 · 지급 미정 · 1주당 1,444원')

    fireEvent.click(screen.getByRole('button', { name: '2026-09-30' }))
    expect(open).toHaveBeenCalledWith(quarterly.url, '_blank', expect.anything())
    open.mockRestore()
  })

  it('배당 공시가 없으면 없다고 알리고, 추이가 한 점뿐이면 그래프를 그리지 않음', async () => {
    response = () =>
      ok(dividends({ payments: [], latest: null, paymentsPerYear: null, recordMonths: [] }))
    renderTab()
    expect(await screen.findByText('최근 여섯 해에 배당 결정 공시가 없습니다')).toBeDefined()
  })

  it('법인을 찾지 못하면(404) 안내하고, 받지 못하면 다시 열라고 알림', async () => {
    response = () => status(404)
    const { unmount } = renderTab()
    expect(await screen.findByText('배당 내역을 찾을 수 없는 종목입니다')).toBeDefined()
    unmount()

    response = () => status(503)
    const second = renderTab()
    expect(
      await screen.findByText('배당 내역을 불러오지 못했습니다. 잠시 뒤 다시 열어 주세요'),
    ).toBeDefined()
    second.unmount()
  })

  it('미국 종목은 달러 금액을 받은 자릿수 그대로 적고, 원문 주소가 없어 날짜만 보이며 다음 배당에 배당락일을 알림', async () => {
    const apple = { market: 'US', code: 'AAPL' } as const
    const monthly = {
      recordDate: '2026-11-30',
      exDate: '2026-11-28',
      payableOn: '2026-12-15',
      perShare: { amount: '0.2740', currency: 'USD' },
      kind: 'MONTHLY',
      trailingYield: '0.0551',
      url: null,
    }
    installBridge(({ path }) =>
      path === '/fundamentals/dividends?market=US&code=AAPL'
        ? ok(
            dividends({
              symbol: apple,
              paymentsPerYear: 12,
              latest: monthly,
              upcoming: monthly,
              payments: [monthly],
            }),
          )
        : status(404),
    )
    renderTab(apple)
    const table = await screen.findByRole('table', { name: '배당 내역' })
    expect(within(table).getAllByRole('row')[1]?.textContent).toBe(
      '2026-11-30 월2026-12-15US$ 0.27405.51%',
    )
    expect(within(table).queryByRole('button')).toBeNull()
    expect(screen.getByLabelText('배당 요약').textContent).toContain('월')
    expect(screen.getByLabelText('다음 배당').textContent).toContain(
      '배당락일은 2026-11-28입니다. 그 전날까지 사야 이번 배당을 받습니다.',
    )
    expect(screen.getByText(/출처는 Massive이며/)).toBeDefined()
  })
})
