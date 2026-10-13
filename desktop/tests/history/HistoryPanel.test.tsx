import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import type { ApiRequest } from '../../src/preload/bridge'
import { useOrderUiStore } from '@renderer/data/store/orderUi'
import { usePanelViewStore } from '@renderer/data/store/panelView'
import { usePanelsStore } from '@renderer/data/store/panels'
import { useStockStore } from '@renderer/data/store/stock'
import { HistoryPanel } from '@renderer/features/history/HistoryPanel'
import { installBridge, ok, status } from '../support/bridge'

const samsung = { market: 'KR', code: '005930' } as const
const nvidia = { market: 'US', code: 'NVDA' } as const
const krw = (amount: string) => ({ amount, currency: 'KRW' as const })
const usd = (amount: string) => ({ amount, currency: 'USD' as const })

const usTrade = {
  disposalId: 'D-2',
  symbol: nvidia,
  brokerOrderId: 'S-2',
  quantity: '10',
  sellPrice: usd('16.22'),
  buyUnitCost: usd('15.10'),
  fee: usd('0.38'),
  tax: usd('0'),
  realized: usd('10.82'),
  realizedKrw: krw('15000'),
  tradePnlKrw: krw('14800'),
  fxPnlKrw: krw('200'),
  returnRate: '0.0716',
  holdingDays: 1,
  lotOrigin: 'AI_RECOMMENDED',
  disposedAt: '2026-09-25T01:00:00Z',
}
const krTrade = {
  ...usTrade,
  disposalId: 'D-1',
  symbol: samsung,
  brokerOrderId: 'S-1',
  sellPrice: krw('72000'),
  buyUnitCost: krw('70000'),
  fee: krw('10'),
  tax: krw('20'),
  realized: krw('19970'),
  realizedKrw: krw('19970'),
  tradePnlKrw: krw('19970'),
  fxPnlKrw: krw('0'),
  returnRate: '0.0285',
  holdingDays: 38,
  lotOrigin: 'MANUAL',
  disposedAt: '2026-08-12T01:00:00Z',
}
const summaryOf = (trades: readonly unknown[], realizedKrw: string) => ({
  realized: { USD: usd('10.82') },
  realizedKrw: krw(realizedKrw),
  tradePnlKrw: krw('14800'),
  fxPnlKrw: krw('200'),
  buyAmount: { USD: usd('151.00') },
  sellAmount: { USD: usd('162.20') },
  costs: { USD: usd('0.38') },
  returnRate: '0.0716',
  count: trades.length,
})
const openOrder = {
  brokerOrderId: 'B-1',
  replacesBrokerOrderId: null,
  symbol: samsung,
  side: 'BUY',
  kind: 'LIMIT',
  timeInForce: 'DAY',
  limitPrice: krw('74200'),
  quantity: '10',
  orderAmount: null,
  status: 'PENDING',
  filledQuantity: '0',
  remaining: '10',
  averageFilledPrice: null,
  filledAmount: null,
  origin: 'MANUAL',
  isPlacedByStockholm: true,
  canAmend: true,
  canCancel: true,
  orderedAt: '2026-10-13T01:00:00Z',
  updatedAt: '2026-10-13T01:00:00Z',
  closedAt: null,
  fee: null,
  tax: null,
}
const filledOrder = {
  ...openOrder,
  brokerOrderId: 'C-1',
  status: 'FILLED',
  filledQuantity: '10',
  remaining: '0',
  averageFilledPrice: krw('74200'),
  filledAmount: krw('742000'),
  canAmend: false,
  canCancel: false,
  closedAt: '2026-09-15T01:00:00Z',
  fee: krw('110'),
  tax: krw('0'),
}

describe('HistoryPanel', () => {
  const requests: ApiRequest[] = []
  const now = new Date('2026-10-13T01:00:00Z')

  beforeEach(() => {
    requests.length = 0
    usePanelsStore.getState().reset()
    usePanelsStore.getState().openPanel('history')
    usePanelViewStore.getState().reset()
    useOrderUiStore.getState().reset()
    useStockStore.getState().reset()
    installBridge((request) => {
      requests.push(request)
      const path = request.path
      if (path === '/session/panel-view' && request.method === 'GET')
        return ok({
          hideAmounts: false,
          portfolioMarket: 'ALL',
          historyTab: 'REALIZED',
          periodUnit: 'MONTH',
          displayCurrency: 'KRW',
        })
      if (path === '/session/panel-view' && request.method === 'PUT') return ok(request.body)
      if (path.startsWith('/history/realized'))
        return ok({
          summary: summaryOf([usTrade, krTrade], '34970'),
          groups: [
            {
              key: { start: '2026-09-01', label: '2026.09' },
              summary: summaryOf([usTrade], '15000'),
              trades: [usTrade],
            },
            {
              key: { start: '2026-08-01', label: '2026.08' },
              summary: summaryOf([krTrade], '19970'),
              trades: [krTrade],
            },
          ],
        })
      if (path.startsWith('/history/orders')) return ok([openOrder, filledOrder])
      if (path.startsWith('/history/trades'))
        return ok({
          groups: [
            {
              key: { start: '2026-09-01', label: '2026.09' },
              buyAmount: { KRW: krw('742000') },
              sellAmount: {},
              count: 1,
              orders: [filledOrder],
            },
          ],
        })
      if (path.startsWith('/history/capital-gains'))
        return ok({
          year: 2026,
          gainKrw: krw('15000'),
          taxableKrw: krw('0'),
          estimatedTaxKrw: krw('0'),
          basicDeductionKrw: krw('2500000'),
          taxRate: '0.22',
        })
      if (path === '/stocks/US/NVDA')
        return ok({
          symbol: nvidia,
          name: 'NVIDIA',
          englishName: 'NVIDIA',
          board: 'NASDAQ',
          securityType: 'STOCK',
          isPreferred: false,
        })
      return status(404)
    })
  })

  function renderPanel() {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return render(
      <QueryClientProvider client={client}>
        <HistoryPanel now={now} />
      </QueryClientProvider>,
    )
  }

  it('손익 탭은 요약·묶음·행을 보이고, 기본 구간은 3개월·월별이며, 통화 토글로 외화를 보임', async () => {
    await act(() => usePanelViewStore.getState().load())
    renderPanel()
    expect((await screen.findByLabelText('손익 요약')).textContent).toContain('34,970원')
    expect(screen.getByLabelText('손익 요약').textContent).toContain('+7.16%')
    const first = requests.find((r) => r.path.startsWith('/history/realized'))
    expect(first?.path).toContain('from=2026-07-13')
    expect(first?.path).toContain('to=2026-10-13')
    expect(first?.path).toContain('unit=MONTH')

    const september = screen.getByLabelText('2026.09 묶음')
    expect(september.textContent).toContain('KST · 🇺🇸 ET')
    expect(await screen.findByText(/NVIDIA/)).toBeDefined()
    expect(september.textContent).toContain('15,000원')
    expect(september.textContent).toContain('AI 추천')
    expect(screen.getByLabelText('2026.08 묶음').textContent).toContain('보유 38일')

    fireEvent.click(screen.getByRole('button', { name: '외화' }))
    expect(screen.getByLabelText('2026.09 묶음').textContent).toContain('$10.82')

    fireEvent.click(screen.getByRole('button', { name: '양도세 손익 보기' }))
    expect((await screen.findByText(/예상 부과액 0원/)).textContent).toContain(
      '기본공제 2,500,000원',
    )
  })

  it('탭·기간 단위는 설정으로 저장되고, 빠른 선택 "오늘" 은 하루 구간을 보냄', async () => {
    await act(() => usePanelViewStore.getState().load())
    renderPanel()
    await screen.findByLabelText('손익 요약')
    fireEvent.click(screen.getByRole('tab', { name: '매매내역' }))
    expect((await screen.findByLabelText('2026.09 매매')).textContent).toContain('매수 742,000원')
    fireEvent.click(screen.getByRole('button', { name: '일별' }))
    fireEvent.click(screen.getByRole('button', { name: '오늘' }))
    await waitFor(() =>
      expect(requests.filter((r) => r.path.startsWith('/history/trades')).at(-1)?.path).toContain(
        'from=2026-10-13',
      ),
    )
    expect(requests.filter((r) => r.path.startsWith('/history/trades')).at(-1)?.path).toContain(
      'unit=DAY',
    )
    const lastSave = requests
      .filter((r) => r.method === 'PUT' && r.path === '/session/panel-view')
      .at(-1)
    expect(lastSave?.body).toEqual(
      expect.objectContaining({ historyTab: 'TRADES', periodUnit: 'DAY' }),
    )
  })

  it('체결내역의 미체결 행은 정정·취소 모달을 열고, 종목을 누르면 네 영역이 바뀌며 패널은 남음', async () => {
    await act(() => usePanelViewStore.getState().load())
    renderPanel()
    await screen.findByLabelText('손익 요약')
    fireEvent.click(await screen.findByRole('button', { name: 'NVIDIA 보기' }))
    expect(useStockStore.getState().current).toEqual(nvidia)
    expect(usePanelsStore.getState().open).toEqual(['history'])

    fireEvent.click(screen.getByRole('tab', { name: '체결내역' }))
    const table = await screen.findByRole('table', { name: '체결내역' })
    expect(table.textContent).toContain('체결 대기')
    expect(table.textContent).toContain('110')

    fireEvent.click(screen.getByRole('button', { name: '미체결 1' }))
    expect(table.querySelectorAll('tbody tr')).toHaveLength(1)
    fireEvent.click(screen.getByRole('button', { name: '정정' }))
    expect(useOrderUiStore.getState().active).toEqual({ kind: 'amend', order: openOrder })
  })
})
