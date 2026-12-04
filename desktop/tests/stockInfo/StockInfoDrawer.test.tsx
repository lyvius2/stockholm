import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen } from '@testing-library/react'
import { useDrawersStore } from '@renderer/data/store/drawers'
import { useStockStore } from '@renderer/data/store/stock'
import { useStockInfoViewStore } from '@renderer/data/store/stockInfoView'
import { StockInfoDrawer } from '@renderer/features/stockInfo/StockInfoDrawer'
import { installBridge, ok, status } from '../support/bridge'

const original = {
  receiptNo: '20261201000001',
  title: '유상증자결정',
  category: 'BAD',
  receivedOn: '2026-12-01',
  firstSeenAt: '2026-12-01T01:05:00Z',
  acceptedAt: null,
  isCorrection: false,
  correctedBy: { receiptNo: '20261202000002', receivedOn: '2026-12-02' },
  url: 'https://dart.fss.or.kr/dsaf001/main.do?rcpNo=20261201000001',
}
const correction = {
  ...original,
  receiptNo: '20261202000002',
  receivedOn: '2026-12-02',
  firstSeenAt: '2026-12-02T00:30:00Z',
  isCorrection: true,
  correctedBy: null,
  url: 'https://dart.fss.or.kr/dsaf001/main.do?rcpNo=20261202000002',
}
const ownership = {
  ...correction,
  receiptNo: '20261202000003',
  title: '임원ㆍ주요주주특정증권등소유상황보고서',
  category: 'OWNERSHIP',
  isCorrection: false,
}

describe('StockInfoDrawer', () => {
  let requests: string[]

  beforeEach(() => {
    requests = []
    useDrawersStore.getState().reset()
    useDrawersStore.getState().openDrawer('stockInfo')
    useStockStore.getState().reset()
    useStockInfoViewStore.getState().reset()
    installBridge(({ path }) => {
      requests.push(path)
      if (path === '/disclosures?market=KR&code=005930')
        return ok({ disclosures: [ownership, correction, original] })
      if (path === '/disclosures?market=KR&code=000660') return ok({ disclosures: [] })
      if (path === '/disclosures?market=US&code=NVDA')
        return ok({
          disclosures: [
            {
              receiptNo: '0001045810-26-000101',
              title: '8-K 수시 보고(실적 발표)',
              category: 'FINANCIAL',
              receivedOn: '2026-12-02',
              firstSeenAt: null,
              acceptedAt: '2026-12-02T21:05:00Z',
              isCorrection: false,
              correctedBy: null,
              url: 'https://www.sec.gov/Archives/edgar/data/1045810/000104581026000101/doc.htm',
            },
          ],
        })
      return status(503)
    })
  })

  function renderDrawer() {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return render(
      <QueryClientProvider client={client}>
        <StockInfoDrawer />
      </QueryClientProvider>,
    )
  }

  /** 서랍은 재무제표 탭으로 열리므로 공시를 보려면 탭을 누름. */
  async function openDisclosures() {
    fireEvent.click(await screen.findByRole('tab', { name: /^공시/ }))
  }

  it('공시를 분류 칩·접수일·감지 시각과 함께 보이고, 정정 공시와 정정된 원본을 구분함', async () => {
    useStockStore.getState().select({ market: 'KR', code: '005930' })
    renderDrawer()
    await openDisclosures()
    const list = await screen.findByRole('list', { name: '공시 목록' })
    const rows = Array.from(list.querySelectorAll('li'))
    expect(rows).toHaveLength(3)
    expect(rows[0]?.textContent).toContain('지분')
    expect(rows[1]?.textContent).toContain('악재')
    expect(rows[1]?.textContent).toContain('[정정] 유상증자결정')
    expect(rows[1]?.textContent).toContain('접수 2026-12-02')
    // 감지 시각은 한국 시간으로 보임(UTC 00:30 → 09:30)
    expect(rows[1]?.textContent).toContain('09:30')
    expect(rows[2]?.textContent).toContain('정정됨 → 2026-12-02')
    expect(rows[2]?.className).toContain('replaced')
    expect(screen.getByRole('tab', { name: '공시 3' })).toHaveProperty('ariaSelected', 'true')
    expect(screen.getAllByRole('tab').map((tab) => tab.textContent)).toEqual([
      '재무제표',
      '배당',
      '산업군',
      '관련 종목',
      '공시 3',
    ])
  })

  it('행을 누르면 DART 원문을 읽기 창에 띄움', async () => {
    useStockStore.getState().select({ market: 'KR', code: '005930' })
    renderDrawer()
    await openDisclosures()
    fireEvent.click(
      await screen.findByRole('button', {
        name: '임원ㆍ주요주주특정증권등소유상황보고서 원문 열기',
      }),
    )
    expect(window.stockholm.reader.open).toHaveBeenCalledWith(ownership.url)
  })

  it('공시가 없으면 없다고 알리고, 불러오지 못하면 오류 문구를 보임', async () => {
    useStockStore.getState().select({ market: 'KR', code: '000660' })
    const first = renderDrawer()
    await openDisclosures()
    expect(await screen.findByText('수집된 공시가 아직 없습니다')).toBeDefined()
    first.unmount()

    useStockStore.getState().select({ market: 'KR', code: '035720' })
    renderDrawer()
    await openDisclosures()
    expect(await screen.findByText(/공시 목록을 불러오지 못했습니다/)).toBeDefined()
  })

  it('미국 종목은 SEC 서류를 접수 시각과 함께 보이고 출처를 SEC로 밝힘', async () => {
    useStockStore.getState().select({ market: 'US', code: 'NVDA' })
    renderDrawer()
    await openDisclosures()
    const list = await screen.findByRole('list', { name: '공시 목록' })
    expect(list.textContent).toContain('8-K 수시 보고(실적 발표)')
    expect(list.textContent).toContain('재무')
    // 접수 시각은 한국 시간으로 보임(UTC 21:05 → 다음 날 06:05)
    expect(list.textContent).toContain('접수 시각 12. 03. 06:05')
    expect(list.textContent).not.toContain('감지')
    expect(screen.getByText('출처 SEC EDGAR')).toBeDefined()
    // 미국 종목도 재무제표를 물음(SEC의 연간 보고서)
    expect(requests.filter((path) => path.startsWith('/fundamentals'))).toEqual([
      '/fundamentals/financials?market=US&code=NVDA',
    ])
  })
})
