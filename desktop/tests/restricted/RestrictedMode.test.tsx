import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import type { ApiRequest } from '../../src/preload/bridge'
import type { ApiUser } from '@renderer/generated/api-user'
import { useAppModalsStore } from '@renderer/data/store/appModals'
import { useDrawersStore } from '@renderer/data/store/drawers'
import { usePanelsStore } from '@renderer/data/store/panels'
import { useSessionStore } from '@renderer/data/store/session'
import { useStockStore } from '@renderer/data/store/stock'
import { useStreamStore } from '@renderer/data/stream/store'
import { MainShell } from '@renderer/layout/MainShell'
import { installBridge, ok, status } from '../support/bridge'

// 제한이 풀리면 차트가 실제 라이브러리를 부르므로 캔버스 없는 가짜로 바꿈
const { fakeLightweightCharts } = await vi.hoisted(() => import('../support/fakeLightweightCharts'))
vi.mock('lightweight-charts', () => fakeLightweightCharts())

const later: ApiUser = {
  userId: 'u_2',
  displayName: '지민',
  role: 'MEMBER',
  status: 'ACTIVE',
  isTotpEnrolled: true,
  tossKeyDecision: 'LATER',
}

function Host() {
  const user = useSessionStore((s) => s.user)
  return <MainShell user={user} />
}

describe('조회 제한 모드(토스 키 없음, F19)', () => {
  const requests: ApiRequest[] = []
  let decision: ApiUser['tossKeyDecision']
  let bridge: ReturnType<typeof installBridge>
  // 등록 뒤 /me 응답을 붙잡아 두는 문(늦은 응답 재현)
  let holdMe: Promise<void> | null = null

  beforeEach(() => {
    requests.length = 0
    decision = 'LATER'
    holdMe = null
    useSessionStore.getState().signOut()
    useStreamStore.getState().reset()
    useDrawersStore.getState().reset()
    usePanelsStore.getState().reset()
    useAppModalsStore.getState().reset()
    useStockStore.getState().reset()
    bridge = installBridge(async (request) => {
      requests.push(request)
      if (request.path === '/session/users') return ok([later])
      if (request.path === '/watchlist')
        return ok({
          groups: [{ groupId: 'g1', name: '관심', sortOrder: 0 }],
          items: [
            {
              groupId: 'g1',
              symbol: { market: 'KR', code: '000660' },
              sortOrder: 0,
              addedAt: '2026-10-01T00:00:00Z',
              name: 'SK하이닉스',
            },
          ],
        })
      if (request.path === '/session/start-stock')
        return ok({ symbol: { market: 'KR', code: '005930' }, reason: 'DEFAULT' })
      if (request.path.startsWith('/stocks/')) return ok({ name: '삼성전자' })
      if (request.path === '/session/step-up') return ok({ lastStepUpAt: '2026-10-15T00:00:00Z' })
      if (request.method === 'PUT' && request.path === '/me/credentials/toss') {
        decision = 'REGISTERED'
        return ok({ result: 'OK', detail: {} })
      }
      if (request.path === '/me') {
        if (holdMe !== null) await holdMe
        return ok({
          ...later,
          tossKeyDecision: decision,
          lockedUntil: null,
          createdAt: '2026-09-27T00:00:00Z',
          email: null,
          slackUserId: null,
          autoStopOnLogout: false,
        })
      }
      return status(404)
    })
  })

  it('배너는 닫을 수 없고, 차트·가격·주문 표는 안내로 바뀌며, 매수를 누르면 주문 모달 대신 등록 모달이 뜸', async () => {
    useSessionStore.getState().signIn(later)
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(
      <QueryClientProvider client={client}>
        <Host />
      </QueryClientProvider>,
    )
    const banner = screen.getByRole('alert')
    expect(banner.textContent).toContain('시세·계좌·주문이 꺼져 있습니다')
    expect(banner.querySelector('button[aria-label="닫기"]')).toBeNull()
    // 차트·가격·주문 영역 셋에 같은 안내가 표시됨
    expect(
      screen.getAllByText('토스증권 키가 등록되지 않아 시세·계좌·주문이 꺼져 있습니다.'),
    ).toHaveLength(4)

    fireEvent.click(screen.getByRole('button', { name: '매수' }))
    const modal = await screen.findByRole('dialog', { name: '🔑 토스증권 키 등록' })
    expect(modal).toBeDefined()
    expect(screen.queryByRole('dialog', { name: /주문/ })).toBeNull()
    // 꺼진 영역은 시세·차트·호가·주문 가능 정보·주문 목록을 요청하지 않음(지수 티커는 공유 시세라 예외)
    const offPaths = [
      '/orders',
      '/market/chart',
      '/market/quote',
      '/market/order-book',
      '/portfolio',
    ]
    expect(requests.filter((r) => offPaths.some((p) => r.path.startsWith(p)))).toEqual([])

    // 급등락 서랍도 비어 있음
    fireEvent.click(screen.getByRole('button', { name: '⚡ 실시간 급등락' }))
    expect(screen.getByRole('complementary').textContent).toContain('지금 등록')
    expect(requests.some((r) => r.path.startsWith('/market/movers'))).toBe(false)

    // 평가금액 패널·관심종목 서랍도 계좌를 조회하지 않고, 종목 시세 구독은 비어 있음(지수 티커만)
    fireEvent.click(screen.getByRole('button', { name: '💰 보유주식 평가금액' }))
    expect(screen.getByRole('dialog', { name: '보유주식 평가금액' }).textContent).toContain(
      '지금 등록',
    )
    fireEvent.click(screen.getByRole('button', { name: '☰ 관심종목' }))
    expect(await screen.findByText('SK하이닉스')).toBeDefined()
    expect(requests.some((r) => r.path.startsWith('/portfolio'))).toBe(false)
    await waitFor(() => expect(useStockStore.getState().current).not.toBeNull())
    for (const call of vi.mocked(bridge.stream.subscribe).mock.calls) expect(call[0]).toEqual([])
  })

  it('등록 모달에서 step-up 뒤 키를 검증하면 세션 요약이 바뀌어 제한이 풀리고 배너가 사라짐', async () => {
    useSessionStore.getState().signIn(later)
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(
      <QueryClientProvider client={client}>
        <Host />
      </QueryClientProvider>,
    )
    fireEvent.click(screen.getByRole('alert').querySelector('button') as HTMLElement)
    await screen.findByRole('dialog', { name: '🔑 토스증권 키 등록' })
    fireEvent.change(screen.getByLabelText('TOTP 6자리'), { target: { value: '123456' } })
    fireEvent.click(screen.getByRole('button', { name: '확인' }))
    fireEvent.change(await screen.findByPlaceholderText('client id'), {
      target: { value: 'id-1' },
    })
    fireEvent.change(screen.getByPlaceholderText('client secret'), { target: { value: 'sec-1' } })
    fireEvent.click(screen.getByRole('button', { name: '검증' }))

    await waitFor(() => expect(useSessionStore.getState().user?.tossKeyDecision).toBe('REGISTERED'))
    await waitFor(() => expect(screen.queryByRole('alert')).toBeNull())
    expect(screen.queryByRole('dialog', { name: '🔑 토스증권 키 등록' })).toBeNull()
    expect(requests.filter((r) => r.path === '/me/credentials/toss')).toHaveLength(1)
  })

  it('등록 완료를 기다리는 동안 다른 모달이 열렸으면 그 모달을 닫지 않음', async () => {
    let releaseMe: () => void = () => undefined
    holdMe = new Promise<void>((resolve) => {
      releaseMe = resolve
    })
    useSessionStore.getState().signIn(later)
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(
      <QueryClientProvider client={client}>
        <Host />
      </QueryClientProvider>,
    )
    fireEvent.click(screen.getByRole('alert').querySelector('button') as HTMLElement)
    await screen.findByRole('dialog', { name: '🔑 토스증권 키 등록' })
    fireEvent.change(screen.getByLabelText('TOTP 6자리'), { target: { value: '123456' } })
    fireEvent.click(screen.getByRole('button', { name: '확인' }))
    fireEvent.change(await screen.findByPlaceholderText('client id'), {
      target: { value: 'id-1' },
    })
    fireEvent.change(screen.getByPlaceholderText('client secret'), { target: { value: 'sec-1' } })
    fireEvent.click(screen.getByRole('button', { name: '검증' }))
    await waitFor(() => expect(requests.some((r) => r.path === '/me')).toBe(true))

    act(() => useAppModalsStore.getState().open('notifications'))
    releaseMe()
    await waitFor(() => expect(useSessionStore.getState().user?.tossKeyDecision).toBe('REGISTERED'))
    await act(() => new Promise((resolve) => setTimeout(resolve, 0)))
    expect(useAppModalsStore.getState().active).toBe('notifications')
  })
})
