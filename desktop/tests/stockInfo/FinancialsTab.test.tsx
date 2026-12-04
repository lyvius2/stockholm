import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { render, screen, within } from '@testing-library/react'
import { FinancialsTab } from '@renderer/features/stockInfo/FinancialsTab'
import { installBridge, ok, status } from '../support/bridge'

const samsung = { market: 'KR', code: '005930' } as const
const krw = (amount: string) => ({ amount, currency: 'KRW' as const })

function year(yearOf: number, revenue: string | null, growth: string | null) {
  return {
    year: yearOf,
    revenue: revenue === null ? null : krw(revenue),
    revenueGrowth: growth,
    grossProfit: revenue === null ? null : krw('131370425000000'),
    operatingIncome: krw('43601051000000'),
    operatingMargin: revenue === null ? null : '0.130696',
    netIncome: krw('45206805000000'),
    earningsPerShare: krw('6605'),
    debtRatio: '0.299371',
    returnOnEquity: '0.103609',
  }
}

describe('FinancialsTab', () => {
  let response: () => ReturnType<typeof ok>

  beforeEach(() => {
    response = () =>
      ok({
        symbol: samsung,
        basis: 'CONSOLIDATED',
        receiptNo: '20260311000001',
        url: 'https://dart.fss.or.kr/dsaf001/main.do?rcpNo=20260311000001',
        fetchedAt: '2026-12-03T00:00:00Z',
        years: [year(2025, '333605938000000', '0.1088'), year(2024, '300870903000000', null)],
      })
    installBridge(({ path }) =>
      path === '/fundamentals/financials?market=KR&code=005930' ? response() : status(404),
    )
  })

  function renderTab(symbol: { market: 'KR' | 'US'; code: string } = samsung) {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return render(
      <QueryClientProvider client={client}>
        <FinancialsTab symbol={symbol} />
      </QueryClientProvider>,
    )
  }

  it('최근 연도의 요약 세 칸과 연도별 표를 억원·백분율로 보임', async () => {
    renderTab()
    const table = await screen.findByRole('table', { name: '재무제표' })
    const rows = within(table).getAllByRole('row')
    expect(rows[0]?.textContent).toBe('연결 · 억원20252024')
    expect(rows[1]?.textContent).toBe('매출액3,336,0593,008,709')
    expect(rows[4]?.textContent).toBe('영업이익률13.07%13.07%')
    expect(rows[6]?.textContent).toBe('EPS6,6056,605')
    expect(rows[8]?.textContent).toBe('ROE10.36%10.36%')
    const summary = screen.getByLabelText('재무 요약')
    expect(summary.textContent).toContain('매출액 · 2025')
    expect(summary.textContent).toContain('전년 대비 +10.88%')
    expect(summary.textContent).toContain('부채비율 29.94%')
  })

  it('금융업처럼 매출액이 없는 연도는 그 칸을 줄표로 비움', async () => {
    response = () =>
      ok({
        symbol: samsung,
        basis: 'SEPARATE',
        receiptNo: '20260311000001',
        url: 'https://dart.fss.or.kr/x',
        fetchedAt: '2026-12-03T00:00:00Z',
        years: [year(2025, null, null)],
      })
    renderTab()
    const table = await screen.findByRole('table', { name: '재무제표' })
    const rows = within(table).getAllByRole('row')
    expect(rows[0]?.textContent).toBe('별도 · 억원2025')
    expect(rows[1]?.textContent).toBe('매출액—')
    expect(rows[4]?.textContent).toBe('영업이익률—')
    expect(screen.getByLabelText('재무 요약').textContent).toContain('전년 대비 —')
  })

  it('연간 보고서가 없으면 없다고 알리고, 다른 실패는 다시 열어 보라고 알림', async () => {
    response = () => status(404, { code: 'NotFoundException', message: '없음' })
    const first = renderTab()
    expect(await screen.findByText(/아직 연간 보고서가 없거나/)).toBeDefined()
    first.unmount()

    response = () => status(503, { code: 'X', message: '실패' })
    const second = renderTab()
    expect(await screen.findByText(/재무제표를 불러오지 못했습니다/)).toBeDefined()
    second.unmount()
  })

  it('미국 종목은 금액을 백만 달러로, 주당이익을 달러 그대로 적고 연간 보고서 기준임을 알림', async () => {
    const usd = (amount: string) => ({ amount, currency: 'USD' as const })
    const apple = { market: 'US', code: 'AAPL' } as const
    installBridge(({ path }) =>
      path === '/fundamentals/financials?market=US&code=AAPL'
        ? ok({
            symbol: apple,
            basis: 'CONSOLIDATED',
            receiptNo: '0000320193-26-000026',
            url: 'https://www.sec.gov/Archives/edgar/data/320193/000032019326000026/',
            fetchedAt: '2026-12-03T00:00:00Z',
            years: [
              {
                year: 2026,
                revenue: usd('478834000000.00'),
                revenueGrowth: '0.150598',
                grossProfit: usd('233602000000.00'),
                operatingIncome: usd('158063000000.00'),
                operatingMargin: '0.330099',
                netIncome: usd('132175000000.00'),
                earningsPerShare: usd('8.98'),
                debtRatio: '2.609039',
                returnOnEquity: '1.179155',
              },
            ],
          })
        : status(404),
    )
    renderTab(apple)
    const table = await screen.findByRole('table', { name: '재무제표' })
    const rows = within(table).getAllByRole('row')
    expect(rows[0]?.textContent).toBe('연결 · 백만 달러2026')
    expect(rows[1]?.textContent).toBe('매출액478,834')
    expect(rows[6]?.textContent).toBe('EPS8.98')
    expect(screen.getByText(/연간 보고서\(10-K\) 기준이며/)).toBeDefined()
    expect(screen.getByRole('button', { name: '연간 보고서 원문 ↗' })).toBeDefined()
  })
})
