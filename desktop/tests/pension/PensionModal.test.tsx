import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { useAppModalsStore } from '@renderer/data/store/appModals'
import { PensionModal } from '@renderer/features/pension/PensionModal'
import { installBridge, ok, status } from '../support/bridge'

function holding(
  rank: number,
  companyName: string,
  statusName: string,
  sharesChange: string | null,
) {
  return {
    rank,
    companyName,
    cusip: `0000000${rank}`,
    shares: '1234567',
    valuation: { amount: '987654321.00', currency: 'USD' },
    status: statusName,
    sharesChange,
    weight: null,
    stake: null,
  }
}

const report = {
  dataset: {
    datasetId: '0001193125-26-456954',
    asOf: '2026-09-30',
    publishedOn: '2026-11-12',
    title: '13F-HR',
    isAmendment: false,
  },
  previousAsOf: '2026-06-30',
  fetchedAt: '2026-11-13T00:00:00Z',
  totalValuation: { amount: '158700000000.00', currency: 'USD' },
  holdings: [
    holding(1, 'NVIDIA CORP', 'INCREASED', '0.062'),
    holding(2, 'APPLE INC', 'DECREASED', '-0.1'),
    holding(3, 'PALANTIR TECHNOLOGIES INC', 'NEW', null),
  ],
  soldOut: [holding(40, 'SLB LIMITED', 'SOLD_OUT', null)],
}

describe('PensionModal', () => {
  let response: () => ReturnType<typeof ok>
  let annualResponse: () => ReturnType<typeof ok>

  beforeEach(() => {
    response = () => ok(report)
    annualResponse = () =>
      ok({
        dataset: { ...report.dataset, datasetId: 'uddi:ccc', asOf: '2025-12-31', title: '연간' },
        previousAsOf: null,
        fetchedAt: '2026-12-03T00:00:00Z',
        totalValuation: { amount: '527509154000000', currency: 'KRW' },
        holdings: [
          {
            rank: 1,
            companyName: 'NVIDIA CORP',
            cusip: null,
            shares: null,
            valuation: { amount: '26340000000000', currency: 'KRW' },
            status: 'UNKNOWN',
            sharesChange: null,
            weight: '0.0479',
            stake: '0.0041',
          },
        ],
        soldOut: [],
      })
    useAppModalsStore.getState().reset()
    useAppModalsStore.getState().open('pension')
    installBridge(({ path }) => {
      if (path === '/pension/quarterly') return response()
      if (path === '/pension/annual') return annualResponse()
      return status(404)
    })
  })

  function renderModal() {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return render(
      <QueryClientProvider client={client}>
        <PensionModal />
      </QueryClientProvider>,
    )
  }

  it('기준일·종목 수·평가액 요약과 보유 종목을 주식 수·평가액·전분기 대비와 함께 보임', async () => {
    renderModal()
    const table = await screen.findByRole('table', { name: '국민연금 13F 보유 종목' })
    const rows = within(table).getAllByRole('row')
    expect(rows).toHaveLength(4)
    expect(rows[1]?.textContent).toContain('NVIDIA CORP')
    expect(rows[1]?.textContent).toContain('1,234,567')
    expect(rows[1]?.textContent).toContain('987,654,321')
    expect(rows[1]?.textContent).toContain('+6.20%')
    expect(rows[1]?.textContent).toContain('추가 매수')
    expect(rows[2]?.textContent).toContain('-10.00%')
    expect(rows[3]?.textContent).toContain('신규')
    const summary = screen.getByLabelText('요약')
    expect(summary.textContent).toContain('2026-09-30')
    expect(summary.textContent).toContain('3개')
    expect(summary.textContent).toContain('$158,700,000,000')
    expect(screen.getByText(/2026-06-30 기준 보유와 견준/)).toBeDefined()
    expect(screen.getByRole('tab', { name: '내 종목' })).toHaveProperty('disabled', true)
  })

  it('전분기 대비로 거르고 회사 이름으로 찾으며, 전량 매도는 앞 분기의 종목을 보임', async () => {
    renderModal()
    const table = await screen.findByRole('table', { name: '국민연금 13F 보유 종목' })

    fireEvent.click(screen.getByRole('button', { name: '신규 편입 1' }))
    expect(within(table).getAllByRole('row')).toHaveLength(2)
    expect(table.textContent).toContain('PALANTIR')

    fireEvent.click(screen.getByRole('button', { name: '전량 매도 1' }))
    expect(table.textContent).toContain('SLB LIMITED')
    expect(table.textContent).not.toContain('NVIDIA')

    fireEvent.click(screen.getByRole('button', { name: '전체 3' }))
    fireEvent.change(screen.getByLabelText('회사 이름 찾기'), { target: { value: 'apple' } })
    expect(within(table).getAllByRole('row')).toHaveLength(2)
    expect(table.textContent).toContain('APPLE INC')

    fireEvent.change(screen.getByLabelText('회사 이름 찾기'), { target: { value: 'zzz' } })
    expect(table.textContent).toContain('해당하는 종목이 없습니다')
  })

  it('받은 자료가 없으면 SEC 연락처 등록을 안내하고, 다른 실패는 다시 열어 보라고 알림', async () => {
    response = () => status(404, { code: 'NotFoundException', message: '없음' })
    const first = renderModal()
    expect(await screen.findByText(/SEC 연락처 이메일을 등록하면/)).toBeDefined()
    first.unmount()

    response = () => status(503, { code: 'X', message: '실패' })
    renderModal()
    expect(await screen.findByText(/보유 자료를 불러오지 못했습니다/)).toBeDefined()
  })

  it('연간 전체 탭은 전 지역 보유를 평가액(억원)·비중·지분율로 보이고, 분기 탭으로 돌아갈 수 있음', async () => {
    renderModal()
    fireEvent.click(await screen.findByRole('tab', { name: '연간 전체' }))
    const table = await screen.findByRole('table', { name: '국민연금 연간 보유 종목' })
    const rows = within(table).getAllByRole('row')
    expect(rows[1]?.textContent).toBe('1NVIDIA CORP263,4004.79%0.41%')
    expect(screen.getByLabelText('요약').textContent).toContain('5,275,091')
    expect(screen.getByLabelText('요약').textContent).toContain('2025-12-31')

    fireEvent.click(screen.getByRole('tab', { name: '분기 13F' }))
    await screen.findByRole('table', { name: '국민연금 13F 보유 종목' })
  })
})
