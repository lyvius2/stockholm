import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { useStockStore } from '@renderer/data/store/stock'
import { IndustryTab, PeersTab } from '@renderer/features/stockInfo/IndustryTabs'
import { installBridge, ok, status } from '../support/bridge'

const samsung = { market: 'KR', code: '005930' } as const
const krw = (amount: string) => ({ amount, currency: 'KRW' as const })

function industry(overrides: Record<string, unknown> = {}) {
  return {
    symbol: samsung,
    industryCode: '26',
    industryName: '전자 부품·컴퓨터·영상·음향·통신장비 제조업',
    asOf: '2026-12-02',
    rank: 1,
    memberCount: 187,
    stockReturn: '0.1',
    industryReturn: '0.0625',
    excessReturn: '0.0375',
    peers: [
      {
        symbol: { market: 'KR', code: '000660' },
        name: 'SK하이닉스',
        marketCap: krw('393000000000000'),
        close: krw('540000'),
        dayChange: '-0.0123',
      },
      {
        symbol: { market: 'KR', code: '066570' },
        name: 'LG전자',
        marketCap: krw('15000000000000'),
        close: krw('92000'),
        dayChange: null,
      },
    ],
    ...overrides,
  }
}

describe('IndustryTabs', () => {
  let response: () => ReturnType<typeof ok>
  let requestCount = 0

  beforeEach(() => {
    requestCount = 0
    useStockStore.getState().reset()
    response = () => ok(industry())
    installBridge(({ path }) => {
      if (path !== '/fundamentals/industry?market=KR&code=005930') return status(404)
      requestCount += 1
      return response()
    })
  })

  function renderTabs(symbol: { market: 'KR' | 'US'; code: string } = samsung) {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return render(
      <QueryClientProvider client={client}>
        <IndustryTab symbol={symbol} />
        <PeersTab symbol={symbol} />
      </QueryClientProvider>,
    )
  }

  it('산업군 이름·순위·20거래일 수익률·산업군 대비를 보이고, 두 탭이 조회 하나를 함께 씀', async () => {
    renderTabs()
    const summary = (await screen.findByLabelText('산업군 요약')).textContent
    expect(summary).toContain('1위')
    expect(summary).toContain('상장 187종목 중')
    expect(summary).toContain('+10.00%')
    expect(summary).toContain('산업군 +6.25%')
    expect(summary).toContain('+3.75%p')
    expect(screen.getByText('전자 부품·컴퓨터·영상·음향·통신장비 제조업')).toBeDefined()
    expect(screen.getByText('표준산업분류 26')).toBeDefined()
    expect(requestCount).toBe(1)
  })

  it('관련 종목은 시가총액을 억원으로, 등락률을 부호와 함께 적고, 종목을 누르면 그 종목으로 바꿈', async () => {
    renderTabs()
    const table = await screen.findByRole('table', { name: '관련 종목' })
    const rows = within(table).getAllByRole('row')
    expect(rows[1]?.textContent).toBe('SK하이닉스 0006603,930,000540,000-1.23%')
    // 직전 거래일 값이 없으면 등락률을 비움
    expect(rows[2]?.textContent).toBe('LG전자 066570150,00092,000—')

    fireEvent.click(screen.getByRole('button', { name: 'SK하이닉스 종목으로 이동' }))
    expect(useStockStore.getState().current).toEqual({ market: 'KR', code: '000660' })
  })

  it('수익률을 모르면 줄표로 비우고, 산업 분류를 아직 받지 못했으면(404) 기다리라고 알리며, 미국 종목은 준비 중임', async () => {
    response = () =>
      ok(industry({ stockReturn: null, industryReturn: null, excessReturn: null, peers: [] }))
    const first = renderTabs()
    const summary = (await screen.findByLabelText('산업군 요약')).textContent
    expect(summary).toContain('산업군 —')
    expect(screen.getByText('같은 산업군에 상장된 다른 종목이 없습니다')).toBeDefined()
    first.unmount()

    response = () => status(404)
    const second = renderTabs()
    expect(await screen.findAllByText(/산업 분류를 아직 받지 못했습니다/)).toHaveLength(2)
    second.unmount()

    renderTabs({ market: 'US', code: 'AAPL' })
    expect(screen.getByText('미국 종목의 산업군은 준비 중입니다')).toBeDefined()
    expect(screen.getByText('미국 종목의 관련 종목은 준비 중입니다')).toBeDefined()
  })
})
