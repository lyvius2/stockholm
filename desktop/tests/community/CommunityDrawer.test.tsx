import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { vi } from 'vitest'
import { useCommunityStore } from '@renderer/data/store/community'
import { useDrawersStore } from '@renderer/data/store/drawers'
import { useStockStore } from '@renderer/data/store/stock'
import { CommunityDrawer } from '@renderer/features/community/CommunityDrawer'
import { installBridge, ok, status } from '../support/bridge'

const samsung = { market: 'KR', code: '005930' } as const
const hynix = { market: 'KR', code: '000660' } as const

function hit(id: string, title: string, publishedAt: string) {
  return {
    documentId: id,
    docType: 'NEWS',
    grade: 'N',
    source: 'google-news',
    title,
    excerpt: '',
    url: `https://news.example/${id}`,
    publishedAt,
    firstSeenAt: '2026-12-02T01:00:00Z',
  }
}

const confirmedTrend = {
  latestDate: '2026-12-04',
  isLatestProvisional: false,
  netBuys: [
    { investor: 'INDIVIDUAL', latest: '714660', shortWindow: '-1200000', longWindow: null },
    { investor: 'FOREIGNER', latest: '-2262327', shortWindow: '3500000', longWindow: null },
    { investor: 'INSTITUTION', latest: '0', shortWindow: '-90', longWindow: null },
  ],
  foreignHolding: { date: '2026-12-04', value: '0.4602' },
  shortSelling: { date: '2026-12-04', value: '0.02224' },
  marginLoan: {
    date: '2026-12-03',
    balance: '16461765',
    balanceRate: '0.0027',
    changeOverShortWindow: '-0.0125',
  },
  program: { date: '2026-12-04', value: '-963395' },
  isDelayed: false,
}

function cellsOf(row: HTMLElement | undefined): string[] {
  return Array.from(row?.querySelectorAll('th, td') ?? []).map((cell) => cell.textContent ?? '')
}

describe('CommunityDrawer', () => {
  let requests: string[]
  let trend: object
  let shortInterest: object

  beforeEach(() => {
    requests = []
    trend = confirmedTrend
    shortInterest = {
      latest: {
        settlementDate: '2026-11-13',
        shares: '305326286',
        averageDailyVolume: '312384862',
        daysToCover: '1.0',
      },
      previousDate: '2026-10-30',
      changeFromPrevious: '0.0921',
      floatRatio: '0.0132',
      floatDate: '2026-09-23',
      isDelayed: false,
    }
    useDrawersStore.getState().reset()
    useCommunityStore.getState().reset()
    useStockStore.getState().reset()
    installBridge(({ path }) => {
      requests.push(path)
      if (path === '/news?market=KR&code=005930')
        return ok({
          hits: [hit('n1', '삼성전자 실적 발표 - 한국경제', '2026-12-02T00:30:00Z')],
          isDelayed: true,
        })
      if (path === '/news?market=KR&code=000660') return ok({ hits: [], isDelayed: false })
      if (path === '/trading-trend?market=KR&code=005930') return ok(trend)
      if (path === '/short-interest?market=US&code=NVDA') return ok(shortInterest)
      if (path === '/stocks/KR/005930')
        return ok({
          symbol: samsung,
          name: '삼성전자',
          englishName: 'Samsung',
          board: 'KOSPI',
          securityType: 'STOCK',
          isPreferred: false,
        })
      return status(404)
    })
  })

  function renderDrawer() {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return render(
      <QueryClientProvider client={client}>
        <CommunityDrawer />
      </QueryClientProvider>,
    )
  }

  it('네 영역의 종목으로 뉴스를 발행 시각과 함께 보이고, 새 기사를 받지 못했으면 지연 칩을 닮', async () => {
    useStockStore.getState().select(samsung)
    renderDrawer()
    const list = await screen.findByRole('list', { name: '뉴스 목록' })
    expect(list.textContent).toContain('삼성전자 실적 발표 - 한국경제')
    // 발행 시각은 한국 시간으로 보임(UTC 00:30 → 09:30)
    expect(list.textContent).toContain('09:30')
    expect(screen.getByText('지연')).toBeDefined()
    expect(await screen.findByText('삼성전자 · 005930')).toBeDefined()
  })

  it('기사는 읽기 창에 띄우고 커뮤니티 링크는 외부 브라우저로 엶', async () => {
    const open = vi.spyOn(window, 'open').mockReturnValue(null)
    useStockStore.getState().select(samsung)
    renderDrawer()
    fireEvent.click(
      await screen.findByRole('button', { name: '삼성전자 실적 발표 - 한국경제 기사 열기' }),
    )
    expect(window.stockholm.reader.open).toHaveBeenCalledWith('https://news.example/n1')
    expect(open).not.toHaveBeenCalled()

    fireEvent.click(screen.getByRole('button', { name: '네이버 종목토론실 ↗' }))
    expect(open).toHaveBeenLastCalledWith(
      'https://finance.naver.com/item/board.naver?code=005930',
      '_blank',
      'noopener',
    )
    open.mockRestore()
  })

  it('종목 행의 💬로 열면 네 영역의 종목은 그대로 두고 그 종목의 뉴스를 보임', async () => {
    useStockStore.getState().select(samsung)
    useCommunityStore.getState().openFor(hynix)
    renderDrawer()

    expect(await screen.findByText('찾은 기사가 없습니다')).toBeDefined()
    expect(requests).toContain('/news?market=KR&code=000660')
    expect(requests).not.toContain('/news?market=KR&code=005930')
    expect(useStockStore.getState().current).toEqual(samsung)
    expect(useDrawersStore.getState().open).toEqual(['community'])
  })

  it('미국 종목은 미국 커뮤니티 링크를 보이고 수급은 묻지 않음', () => {
    useStockStore.getState().select({ market: 'US', code: 'NVDA' })
    renderDrawer()
    expect(screen.getByRole('button', { name: 'StockTwits ↗' })).toBeDefined()
    expect(screen.queryByRole('button', { name: '네이버 종목토론실 ↗' })).toBeNull()
    expect(screen.queryByRole('region', { name: '수급 요약' })).toBeNull()
    expect(requests.some((path) => path.startsWith('/trading-trend'))).toBe(false)
  })

  it('미국 종목은 공매도 잔고를 결제일·직전 대비 증감률·유동 주식 대비 비율과 함께 보임', async () => {
    useStockStore.getState().select({ market: 'US', code: 'NVDA' })
    renderDrawer()
    const text = (await screen.findByLabelText('공매도 잔고')).textContent ?? ''
    expect(text).toContain('공매도 잔고 11/13')
    expect(text).toContain('305,326,286주')
    expect(text).toContain('직전보다 +9.21%')
    expect(text).toContain('1.32%')
    expect(text).toContain('1.0일')
    expect(text).toContain('312,384,862주')
    expect(within(screen.getByRole('region', { name: '수급 심리' })).queryByText('지연')).toBeNull()
  })

  it('공매도 잔고 자료가 없는 미국 종목은 없다고 알리고, 전에 받은 값으로 답했으면 지연 칩을 닮', async () => {
    shortInterest = {
      latest: null,
      previousDate: null,
      changeFromPrevious: null,
      floatRatio: null,
      floatDate: null,
      isDelayed: true,
    }
    useStockStore.getState().select({ market: 'US', code: 'NVDA' })
    renderDrawer()
    expect(await screen.findByText('이 종목은 공매도 잔고 자료가 없습니다')).toBeDefined()
    expect(
      within(screen.getByRole('region', { name: '수급 심리' })).getByText('지연'),
    ).toBeDefined()
  })

  it('국내 종목은 투자자별 순매수를 부호·색과 함께 보이고, 값이 없는 칸은 줄표로 채움', async () => {
    useStockStore.getState().select(samsung)
    renderDrawer()
    const table = await screen.findByRole('table', { name: '투자자별 순매수' })
    const rows = within(table).getAllByRole('row')
    expect(rows[0]?.textContent).toContain('12/04')
    expect(rows[0]?.textContent).not.toContain('잠정')
    expect(cellsOf(rows[1])).toEqual(['개인', '+714,660', '-1,200,000', '—'])
    expect(cellsOf(rows[2])).toEqual(['외국인', '-2,262,327', '+3,500,000', '—'])
    expect(cellsOf(rows[3])).toEqual(['기관', '0', '-90', '—'])
    expect(within(rows[1] as HTMLElement).getByText('+714,660').className).toContain('up')
    expect(within(rows[2] as HTMLElement).getByText('-2,262,327').className).toContain('down')
  })

  it('수급 지표는 항목마다 기준일을 붙여 보이고 신용 잔고는 5일 전과 견준 증감률을 함께 보임', async () => {
    useStockStore.getState().select(samsung)
    renderDrawer()
    const text = (await screen.findByLabelText('수급 지표')).textContent ?? ''
    expect(text).toContain('외국인 보유 12/04')
    expect(text).toContain('46.02%')
    expect(text).toContain('2.22%')
    expect(text).toContain('신용 잔고 12/03')
    expect(text).toContain('16,461,765주 (0.27%)')
    expect(text).toContain('5일 전보다 -1.25%')
    expect(text).toContain('-963,395주')
  })

  it('장중 잠정 기록이면 잠정 칩을 달고, 저장해 둔 기록으로 만든 요약이면 지연 칩을 닮', async () => {
    trend = {
      ...confirmedTrend,
      isLatestProvisional: true,
      isDelayed: true,
      netBuys: [
        { investor: 'INDIVIDUAL', latest: null, shortWindow: null, longWindow: null },
        { investor: 'FOREIGNER', latest: '5', shortWindow: null, longWindow: null },
        { investor: 'INSTITUTION', latest: '-5', shortWindow: null, longWindow: null },
      ],
    }
    useStockStore.getState().select(samsung)
    renderDrawer()
    const table = await screen.findByRole('table', { name: '투자자별 순매수' })
    expect(within(table).getByText('잠정')).toBeDefined()
    expect(cellsOf(within(table).getAllByRole('row')[1])).toEqual(['개인', '—', '—', '—'])
    const section = screen.getByRole('region', { name: '수급 요약' })
    expect(within(section).getByText('지연')).toBeDefined()
  })

  it('수급 자료가 없는 종목은 없다고 알리고, 불러오지 못하면 오류 문구를 보임', async () => {
    trend = { ...confirmedTrend, latestDate: null }
    useStockStore.getState().select(samsung)
    const first = renderDrawer()
    expect(await screen.findByText('이 종목은 수급 자료가 없습니다')).toBeDefined()
    first.unmount()

    useCommunityStore.getState().openFor(hynix)
    renderDrawer()
    expect(
      await screen.findByText('수급을 불러오지 못했습니다. 잠시 뒤 다시 열어 주세요'),
    ).toBeDefined()
  })
})
