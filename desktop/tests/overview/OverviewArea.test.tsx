import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen } from '@testing-library/react'
import { useCommunityStore } from '@renderer/data/store/community'
import { useDrawersStore } from '@renderer/data/store/drawers'
import { useStockStore } from '@renderer/data/store/stock'
import { OverviewArea } from '@renderer/features/overview/OverviewArea'
import { installBridge, ok, status } from '../support/bridge'

const samsung = { market: 'KR', code: '005930' } as const
const krw = (amount: string) => ({ amount, currency: 'KRW' as const })

function disclosure(index: number) {
  return {
    receiptNo: `2026120200000${index}`,
    title: `공시 ${index}`,
    category: 'NOTICE',
    receivedOn: '2026-12-02',
    firstSeenAt: '2026-12-02T01:00:00Z',
    acceptedAt: null,
    isCorrection: false,
    correctedBy: null,
    url: `https://dart.fss.or.kr/x${index}`,
  }
}

function hit(index: number) {
  return {
    documentId: `n${index}`,
    docType: 'NEWS',
    grade: 'N',
    source: 'google-news',
    title: `기사 ${index}`,
    excerpt: '',
    url: `https://news.example/${index}`,
    publishedAt: '2026-12-02T00:30:00Z',
    firstSeenAt: '2026-12-02T01:00:00Z',
  }
}

describe('OverviewArea', () => {
  let requests: string[]

  beforeEach(() => {
    requests = []
    useDrawersStore.getState().reset()
    useCommunityStore.getState().reset()
    useStockStore.getState().reset()
    installBridge(({ path }) => {
      requests.push(path)
      if (path === '/fundamentals/financials?market=KR&code=005930')
        return ok({
          symbol: samsung,
          basis: 'CONSOLIDATED',
          receiptNo: '20260311000001',
          url: 'https://dart.fss.or.kr/x',
          fetchedAt: '2026-12-03T00:00:00Z',
          years: [
            {
              year: 2025,
              revenue: krw('333605938000000'),
              revenueGrowth: '0.1088',
              grossProfit: null,
              operatingIncome: krw('43601051000000'),
              operatingMargin: '0.13',
              netIncome: krw('45206805000000'),
              earningsPerShare: krw('6605'),
              debtRatio: '0.29',
              returnOnEquity: '0.103609',
            },
          ],
        })
      if (path === '/disclosures?market=KR&code=005930')
        return ok({ disclosures: [1, 2, 3, 4, 5, 6, 7].map(disclosure) })
      if (path === '/news?market=KR&code=005930')
        return ok({ hits: [1, 2, 3, 4, 5, 6].map(hit), isDelayed: false })
      if (path === '/disclosures?market=US&code=NVDA') return ok({ disclosures: [disclosure(1)] })
      if (path === '/news?market=US&code=NVDA') return ok({ hits: [], isDelayed: false })
      return status(404)
    })
  })

  function renderArea() {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return render(
      <QueryClientProvider client={client}>
        <OverviewArea />
      </QueryClientProvider>,
    )
  }

  it('종목이 없으면 안내만, 종목이 있으면 재무 한눈에와 최근 공시·뉴스를 다섯 건씩 보임', async () => {
    const first = renderArea()
    expect(screen.getByText('종목을 고르면 개요가 보입니다')).toBeDefined()
    first.unmount()

    useStockStore.getState().select(samsung)
    renderArea()
    const financial = await screen.findByLabelText('재무 한눈에')
    expect(financial.textContent).toContain('2025')
    expect(financial.textContent).toContain('3,336,059')
    expect(financial.textContent).toContain('436,010')
    expect(financial.textContent).toContain('10.36%')
    const disclosures = await screen.findByRole('list', { name: '공시 목록' })
    expect(disclosures.querySelectorAll('li')).toHaveLength(5)
    const news = await screen.findByRole('list', { name: '뉴스 목록' })
    expect(news.querySelectorAll('li')).toHaveLength(5)
    expect(screen.getByRole('tab', { name: '매수 토론' })).toHaveProperty('disabled', true)
  })

  it('전체 보기는 종목 정보 서랍과 커뮤니티 서랍을 엶', async () => {
    useStockStore.getState().select(samsung)
    renderArea()
    await screen.findByRole('list', { name: '공시 목록' })

    fireEvent.click(screen.getAllByRole('button', { name: '전체 보기' })[0] as HTMLElement)
    expect(useDrawersStore.getState().open).toEqual(['stockInfo'])

    fireEvent.click(screen.getAllByRole('button', { name: '전체 보기' })[1] as HTMLElement)
    // 좌우 서랍은 배타적이라 커뮤니티가 열리면 종목 정보는 닫힘
    expect(useDrawersStore.getState().open).toEqual(['community'])
    expect(useCommunityStore.getState().target).toEqual(samsung)
  })

  it('미국 종목도 재무제표를 묻고, 재무제표가 없으면 재무 한눈에를 숨기며 공시와 뉴스는 보임', async () => {
    useStockStore.getState().select({ market: 'US', code: 'NVDA' })
    renderArea()
    await screen.findByRole('list', { name: '공시 목록' })
    expect(await screen.findByText('찾은 기사가 없습니다')).toBeDefined()
    expect(screen.queryByLabelText('재무 한눈에')).toBeNull()
    expect(requests.filter((path) => path.startsWith('/fundamentals'))).toEqual([
      '/fundamentals/financials?market=US&code=NVDA',
    ])
  })
})
