import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen } from '@testing-library/react'
import type { ApiUser } from '@renderer/generated/api-user'
import { useAppModalsStore } from '@renderer/data/store/appModals'
import { useDrawersStore } from '@renderer/data/store/drawers'
import { useSessionStore } from '@renderer/data/store/session'
import { useStreamStore } from '@renderer/data/stream/store'
import { MainShell } from '@renderer/layout/MainShell'
import { installBridge, ok, status } from './support/bridge'

// 종목이 정해지면 차트가 실제 라이브러리를 부르므로 캔버스 없는 가짜로 바꿈
const { fakeLightweightCharts } = await vi.hoisted(() => import('./support/fakeLightweightCharts'))
vi.mock('lightweight-charts', () => fakeLightweightCharts())

const walter: ApiUser = {
  userId: 'u_1',
  displayName: '월터',
  role: 'ADMIN',
  status: 'ACTIVE',
  isTotpEnrolled: true,
  tossKeyDecision: 'REGISTERED',
}

/** App 처럼 세션 store 의 사용자를 MainShell 에 넘김. */
function Host() {
  const user = useSessionStore((s) => s.user)
  return <MainShell user={user} />
}

describe('MainShell 세션 수명주기', () => {
  beforeEach(() => {
    useSessionStore.getState().signOut()
    useStreamStore.getState().reset()
    useDrawersStore.getState().reset()
    useAppModalsStore.getState().reset()
  })

  it('⌘L·⌘J 로 서랍을 열고 좌우는 배타이며 Esc 로 닫음, 로그아웃하면 서랍도 닫힘', async () => {
    installBridge(({ path }) =>
      path === '/session/users'
        ? ok([walter])
        : path === '/watchlist'
          ? ok({ groups: [], items: [] })
          : status(404),
    )
    useSessionStore.getState().signIn(walter)
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(
      <QueryClientProvider client={client}>
        <Host />
      </QueryClientProvider>,
    )
    fireEvent.keyDown(window, { key: 'l', metaKey: true })
    expect(await screen.findByRole('complementary', { name: '관심종목' })).toBeDefined()
    expect(screen.getByRole('button', { name: '☰ 관심종목' }).getAttribute('aria-pressed')).toBe(
      'true',
    )

    fireEvent.keyDown(window, { key: 'j', metaKey: true })
    expect(screen.queryByRole('complementary', { name: '관심종목' })).toBeNull()
    expect(screen.getByRole('complementary', { name: '실시간 급등락' })).toBeDefined()

    fireEvent.keyDown(window, { key: 'Escape' })
    expect(screen.queryByRole('complementary')).toBeNull()

    fireEvent.click(screen.getByRole('button', { name: '⚡ 실시간 급등락' }))
    expect(screen.getByRole('complementary', { name: '실시간 급등락' })).toBeDefined()
    act(() => useSessionStore.getState().signOut())
    expect(useDrawersStore.getState().open).toEqual([])
  })

  it('사용자 메뉴의 회원정보 변경은 모달을 열고 Esc 로 닫히며, 로그아웃하면 모달도 닫힘', async () => {
    installBridge(({ path }) =>
      path === '/session/users'
        ? ok([walter])
        : path === '/assets/consent'
          ? ok({ status: 'NONE', consentedAt: null, expiresAt: null })
          : status(404),
    )
    useSessionStore.getState().signIn(walter)
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(
      <QueryClientProvider client={client}>
        <Host />
      </QueryClientProvider>,
    )
    fireEvent.click(screen.getByRole('button', { name: '👤 월터' }))
    fireEvent.click(screen.getByRole('menuitem', { name: '👤 회원정보 변경' }))
    expect(await screen.findByRole('dialog', { name: '👤 회원정보 · 월터' })).toBeDefined()
    fireEvent.keyDown(window, { key: 'Escape' })
    expect(screen.queryByRole('dialog', { name: '👤 회원정보 · 월터' })).toBeNull()

    fireEvent.click(screen.getByRole('button', { name: '👤 월터' }))
    fireEvent.click(screen.getByRole('menuitem', { name: '💰 자산 조회' }))
    expect(await screen.findByRole('dialog', { name: '💰 내 자산 · 월터' })).toBeDefined()
    expect(await screen.findByRole('region', { name: '금융결제원 동의' })).toBeDefined()
    fireEvent.keyDown(window, { key: 'Escape' })
    expect(screen.queryByRole('dialog', { name: '💰 내 자산 · 월터' })).toBeNull()

    fireEvent.click(screen.getByRole('button', { name: '👤 월터' }))
    fireEvent.click(screen.getByRole('menuitem', { name: '🔔 알림 설정' }))
    expect(await screen.findByRole('dialog', { name: '🔔 알림 설정 · 월터' })).toBeDefined()
    act(() => useSessionStore.getState().signOut())
    expect(screen.queryByRole('dialog', { name: '🔔 알림 설정 · 월터' })).toBeNull()
  })

  it('⌘E·⌘H 로 패널을 열고 둘은 나란히 남으며, Esc 는 패널을 먼저 닫고 그다음 서랍을 닫음', async () => {
    installBridge(({ path }) =>
      path === '/session/users'
        ? ok([walter])
        : path === '/watchlist'
          ? ok({ groups: [], items: [] })
          : status(404),
    )
    useSessionStore.getState().signIn(walter)
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(
      <QueryClientProvider client={client}>
        <Host />
      </QueryClientProvider>,
    )
    fireEvent.keyDown(window, { key: 'l', metaKey: true })
    fireEvent.keyDown(window, { key: 'e', metaKey: true })
    fireEvent.keyDown(window, { key: 'h', metaKey: true })
    expect(await screen.findByRole('dialog', { name: '보유주식 평가금액' })).toBeDefined()
    expect(screen.getByRole('dialog', { name: '거래내역' })).toBeDefined()
    expect(screen.getByRole('complementary', { name: '관심종목' })).toBeDefined()
    expect(screen.getByRole('button', { name: '📒 거래내역' }).getAttribute('aria-pressed')).toBe(
      'true',
    )

    fireEvent.keyDown(window, { key: 'Escape' })
    expect(screen.queryByRole('dialog', { name: '거래내역' })).toBeNull()
    expect(screen.getByRole('dialog', { name: '보유주식 평가금액' })).toBeDefined()
    fireEvent.keyDown(window, { key: 'Escape' })
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(screen.getByRole('complementary', { name: '관심종목' })).toBeDefined()
    fireEvent.keyDown(window, { key: 'Escape' })
    expect(screen.queryByRole('complementary')).toBeNull()
  })

  it('로그인 동안 스트림을 열고, main 이 세션 종료를 알리면 비우고 로그인 모달로 가며 DOM 에 직전 사용자 데이터가 남지 않음', async () => {
    const bridge = installBridge(({ path }) =>
      path === '/session/users'
        ? ok([walter])
        : path === '/session/start-stock'
          ? ok({ symbol: { market: 'KR', code: '005930' }, reason: 'DEFAULT' })
          : path.startsWith('/stocks/')
            ? ok({ name: '삼성전자' })
            : status(404),
    )
    let sessionEnded: (() => void) | null = null
    vi.mocked(bridge.session.onEnded).mockImplementation((listener) => {
      sessionEnded = listener
      return () => undefined
    })
    useSessionStore.getState().signIn(walter)
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(
      <QueryClientProvider client={client}>
        <Host />
      </QueryClientProvider>,
    )
    expect(screen.queryByRole('dialog', { name: '로그인' })).toBeNull()
    expect(bridge.stream.subscribe).toHaveBeenCalledWith([])
    expect(await screen.findByText('삼성전자 · 005930')).toBeDefined()
    expect(screen.getByRole('button', { name: '👤 월터' })).toBeDefined()

    act(() => useStreamStore.getState().setConnection('open'))
    act(() => {
      useStreamStore.getState().applyMessages([
        {
          type: 'quote',
          symbol: { market: 'KR', code: '005930' },
          quote: { last: { amount: '74300', currency: 'KRW' }, asOf: '2026-10-17T01:00:00Z' },
        },
      ])
    })
    act(() => (sessionEnded as (() => void) | null)?.())

    expect(useSessionStore.getState().user).toBeNull()
    expect(await screen.findByRole('dialog', { name: '로그인' })).toBeDefined()
    expect(bridge.stream.close).toHaveBeenCalledTimes(1)
    expect(useStreamStore.getState().connection).toBe('closed')
    // 흐려진 배경에 직전 사용자의 이름·종목·시세가 남지 않음(로그인 모달의 사용자 목록은 공개 요약이라 예외)
    expect(screen.queryByText('삼성전자 · 005930')).toBeNull()
    expect(screen.queryByRole('button', { name: '👤 월터' })).toBeNull()
    expect(document.body.textContent).not.toContain('74,300')
    expect(useStreamStore.getState().quotes).toEqual({})
  })
})
