import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen } from '@testing-library/react'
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

describe('CommunityDrawer', () => {
  let requests: string[]

  beforeEach(() => {
    requests = []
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

  it('미국 종목은 미국 커뮤니티 링크를 보임', () => {
    useStockStore.getState().select({ market: 'US', code: 'NVDA' })
    renderDrawer()
    expect(screen.getByRole('button', { name: 'StockTwits ↗' })).toBeDefined()
    expect(screen.queryByRole('button', { name: '네이버 종목토론실 ↗' })).toBeNull()
  })
})
