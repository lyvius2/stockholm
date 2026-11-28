import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import type { ApiRequest } from '../../src/preload/bridge'
import type { ApiAssetConsent } from '@renderer/generated/api-asset-consent'
import type { ApiAssetSnapshot } from '@renderer/generated/api-asset-snapshot'
import type { ApiUser } from '@renderer/generated/api-user'
import { useAppModalsStore } from '@renderer/data/store/appModals'
import { AssetModal } from '@renderer/features/asset/AssetModal'
import { installBridge, ok, status } from '../support/bridge'

const walter: ApiUser = {
  userId: 'u_1',
  displayName: '월터',
  role: 'ADMIN',
  status: 'ACTIVE',
  isTotpEnrolled: true,
  tossKeyDecision: 'REGISTERED',
}
const asOf = '2026-10-13T00:12:00Z'
const snapshot: ApiAssetSnapshot = {
  assets: [
    {
      institution: '국민은행',
      maskedAccount: '****1234',
      kind: 'DEPOSIT',
      balance: { amount: '1500000', currency: 'KRW' },
      asOf,
    },
    {
      institution: '신한은행',
      maskedAccount: '****9999',
      kind: 'LOAN',
      balance: { amount: '500000', currency: 'KRW' },
      asOf,
    },
    { institution: '우리은행', maskedAccount: '****0001', kind: 'SAVINGS', balance: null, asOf },
  ],
  totals: {
    assetTotal: { amount: '1500000', currency: 'KRW' },
    cash: { amount: '1500000', currency: 'KRW' },
    investment: { amount: '0', currency: 'KRW' },
    debt: { amount: '500000', currency: 'KRW' },
    uncountedAccounts: 1,
  },
  fetchedAt: asOf,
  isStale: false,
}
const active: ApiAssetConsent = {
  status: 'ACTIVE',
  consentedAt: '2026-10-01T00:00:00Z',
  expiresAt: '2027-01-01T00:00:00Z',
}
const none: ApiAssetConsent = { status: 'NONE', consentedAt: null, expiresAt: null }

describe('AssetModal', () => {
  const requests: ApiRequest[] = []
  let consent: ApiAssetConsent
  let assetsResponse: () => ReturnType<typeof ok>

  beforeEach(() => {
    requests.length = 0
    consent = active
    assetsResponse = () => ok(snapshot)
    useAppModalsStore.getState().reset()
    useAppModalsStore.getState().open('asset')
    installBridge((request) => {
      requests.push(request)
      if (request.path === '/assets/consent' && request.method === 'GET') return ok(consent)
      if (request.path === '/assets/consent' && request.method === 'POST')
        return ok({ authorizeUrl: 'https://kftc.example/authorize?state=s-1' })
      if (request.path === '/assets' && request.method === 'GET') return assetsResponse()
      return status(404)
    })
  })

  function renderModal() {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return render(
      <QueryClientProvider client={client}>
        <AssetModal user={walter} />
      </QueryClientProvider>,
    )
  }

  it('동의가 없으면 안내 카드만 보이고 자산은 받지 않으며, 동의 시작은 데몬이 준 주소를 기본 브라우저로 염', async () => {
    consent = none
    const open = vi.spyOn(window, 'open').mockImplementation(() => null)
    renderModal()
    expect(await screen.findByRole('region', { name: '금융결제원 동의' })).toBeDefined()
    expect(screen.queryByRole('table')).toBeNull()

    fireEvent.click(screen.getByRole('button', { name: '브라우저에서 동의하기' }))
    await waitFor(() =>
      expect(open).toHaveBeenCalledWith(
        'https://kftc.example/authorize?state=s-1',
        '_blank',
        'noopener',
      ),
    )
    expect((await screen.findByRole('status')).textContent).toContain('동의 확인')
    expect(requests.some((r) => r.path === '/assets' && r.method === 'GET')).toBe(false)

    // 외부 브라우저에서 돌아오면(창 focus) 동의 상태를 다시 받고, 유효해졌으면 자산도 받음
    consent = active
    fireEvent.focus(window)
    expect(await screen.findByRole('table', { name: '기관별 계좌' })).toBeDefined()
    expect(requests.filter((r) => r.path === '/assets/consent' && r.method === 'GET')).toHaveLength(
      2,
    )
    open.mockRestore()
  })

  it('동의가 유효하면 요약과 표를 보이고, 부채는 음수·잔액 모르는 계좌는 미동의로 표시하며, 새로고침은 다시 받되 1분 안이면 직전 결과라고 알림', async () => {
    renderModal()
    const table = await screen.findByRole('table', { name: '기관별 계좌' })
    expect(screen.getByRole('dialog', { name: '💰 내 자산 · 월터' }).textContent).toContain(
      '10/13 09:12 조회',
    )
    expect(screen.getByText('총자산').nextElementSibling?.textContent).toBe('1,500,000원')
    expect(screen.getByText('부채 −500,000원 별도')).toBeDefined()
    expect(screen.getByText('잔액 미조회 1건 제외')).toBeDefined()
    expect(table.textContent).toContain('−500,000')
    expect(table.textContent).toContain('미동의')
    // 계좌는 끝 4자리만: 다섯 자리 이상 이어지는 숫자가 없어야 함
    expect(table.textContent).not.toMatch(/\d{5,}/)
    expect(screen.getByText('****9999')).toBeDefined()

    fireEvent.click(screen.getByRole('button', { name: '새로고침' }))
    await waitFor(() =>
      expect(requests.filter((r) => r.path === '/assets' && r.method === 'GET')).toHaveLength(2),
    )
    expect((await screen.findByRole('status')).textContent).toContain('1분')

    // 조회가 실패해 stale인 직전 결과가 오면 fetchedAt이 같아도 1분 제한 안내를 띄우지 않음
    assetsResponse = () => ok({ ...snapshot, isStale: true })
    fireEvent.click(screen.getByRole('button', { name: '새로고침' }))
    expect(await screen.findByText('직전 결과')).toBeDefined()
    expect(screen.queryByRole('status')).toBeNull()
  })

  it('동의는 유효한데 자산 조회가 428 이면 동의 카드로 가고, 직전 결과면 칩으로 알림', async () => {
    assetsResponse = () => status(428, { code: 'ConsentRequiredException', message: '동의가 없음' })
    renderModal()
    expect(await screen.findByRole('region', { name: '금융결제원 동의' })).toBeDefined()
  })

  it('이번 조회가 실패해 직전 결과를 받으면 직전 결과 칩을 보임', async () => {
    assetsResponse = () => ok({ ...snapshot, isStale: true })
    renderModal()
    expect(await screen.findByText('직전 결과')).toBeDefined()
  })
})
