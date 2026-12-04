import { useQueryClient } from '@tanstack/react-query'
import { useCallback, useEffect, useState } from 'react'
import type { ApiUser } from '@renderer/generated/api-user'
import { localClient } from '@renderer/data/client/LocalClient'
import { sessionApi } from '@renderer/data/api/session'
import { useSessionStore } from '@renderer/data/store/session'
import { useMarketStream } from '@renderer/data/stream/useMarketStream'
import { useCurrentStock } from '@renderer/data/stock/useCurrentStock'
import { useAppModalsStore } from '@renderer/data/store/appModals'
import { useChartViewStore } from '@renderer/data/store/chartView'
import { useCommunityStore } from '@renderer/data/store/community'
import { useDrawersStore, useIsDrawerOpen, useOpenWidth } from '@renderer/data/store/drawers'
import {
  DEFAULT_LAYOUT_VIEW,
  MAX_AREA_PERCENT,
  MIN_AREA_PERCENT,
  commitAreaRatio,
  resetAreaRatio,
  useLayoutViewStore,
  type AreaRatioKey,
} from '@renderer/data/store/layoutView'
import { usePanelViewStore } from '@renderer/data/store/panelView'
import { useIsPanelOpen, usePanelsStore } from '@renderer/data/store/panels'
import { useStockStore, type StartReason } from '@renderer/data/store/stock'
import { useStockInfoViewStore } from '@renderer/data/store/stockInfoView'
import { ChartArea } from '@renderer/features/chart/ChartArea'
import { PriceArea } from '@renderer/features/price/PriceArea'
import { PollingFallbackAgent } from '@renderer/features/price/PollingFallbackAgent'
import { OrderArea } from '@renderer/features/order/OrderArea'
import { CommunityDrawer } from '@renderer/features/community/CommunityDrawer'
import { OverviewArea } from '@renderer/features/overview/OverviewArea'
import { PensionModal } from '@renderer/features/pension/PensionModal'
import { MoversDrawer } from '@renderer/features/ranking/MoversDrawer'
import { StockInfoDrawer } from '@renderer/features/stockInfo/StockInfoDrawer'
import { WatchlistDrawer } from '@renderer/features/watchlist/WatchlistDrawer'
import { NotificationsModal } from '@renderer/features/account/NotificationsModal'
import { ProfileModal } from '@renderer/features/account/ProfileModal'
import { AdminModal } from '@renderer/features/admin/AdminModal'
import { AssetModal } from '@renderer/features/asset/AssetModal'
import { NotificationToasts } from '@renderer/features/notifications/NotificationToasts'
import { RestrictedNotice } from '@renderer/features/restricted/RestrictedNotice'
import { TossKeyModal } from '@renderer/features/restricted/TossKeyModal'
import { isRestricted } from '@renderer/features/restricted/restrictedMode'
import { HistoryPanel } from '@renderer/features/history/HistoryPanel'
import { PortfolioPanel } from '@renderer/features/portfolio/PortfolioPanel'
import { SearchPopover } from '@renderer/features/search/SearchPopover'
import { Toast } from '@renderer/shared/ui/Toast'
import { LoginModal } from '@renderer/features/login/LoginModal'
import { Splitter } from './Splitter'
import { StatusBar } from './StatusBar'
import { TopBar } from './TopBar'

// 기본 종목으로 시작할 때는 토스트 없음(설계)
const START_TOASTS: Partial<Record<StartReason, string>> = {
  LAST_VIEWED: '직전에 보던 종목입니다',
  LARGEST_POSITION: '보유 중 평가금액이 가장 큰 종목을 열었습니다',
}

/** 메인 화면 골격: 상단 바 두 줄 + 네 영역(좌 6 : 우 4, 좌 7:3, 우 4:6) + 상태줄. 로그인 전에는 빈 채로 흐려짐. */
export function MainShell({ user }: { readonly user: ApiUser | null }) {
  const queryClient = useQueryClient()
  const signOut = useSessionStore((s) => s.signOut)
  // 로그인해 있는 동안 데몬 실시간 스트림을 열어 유지함(지수 티커는 종목 없이도 전달됨)
  useMarketStream(user !== null)
  // 시작 종목 → 현재 종목 → 실시간 구독·직전 종목 저장
  useCurrentStock(user !== null)
  // 차트·패널·배치 설정은 로그인마다 그 사용자 것을 읽고, 나가면 비움
  useEffect(() => {
    if (user === null) return undefined
    void useChartViewStore.getState().load()
    void usePanelViewStore.getState().load()
    void useLayoutViewStore.getState().load()
    return () => {
      useChartViewStore.getState().reset()
      usePanelViewStore.getState().reset()
      useLayoutViewStore.getState().reset()
    }
  }, [user])
  // 구분선을 끄는 동안은 미리보기 값으로 그리고, 놓으면 설정에 저장됨
  const layout = useLayoutViewStore((s) => s.view)
  const isLayoutLoaded = useLayoutViewStore((s) => s.isLoaded)
  const isLayoutLoadFailed = useLayoutViewStore((s) => s.isLoadFailed)
  // 설정을 읽기 전의 변경은 저장되지 않고 늦은 응답에 덮이므로 읽을 때까지 구분선을 잠금
  const splitterLock = isLayoutLoadFailed
    ? '배치 설정을 읽지 못해 비율을 저장할 수 없습니다'
    : isLayoutLoaded
      ? undefined
      : '배치 설정을 읽는 중입니다'
  const [preview, setPreview] = useState<Partial<Record<AreaRatioKey, number>>>({})
  const ratio = (key: AreaRatioKey) => preview[key] ?? layout[key]
  function splitter(key: AreaRatioKey, orientation: 'vertical' | 'horizontal', label: string) {
    return (
      <Splitter
        orientation={orientation}
        label={label}
        value={ratio(key)}
        min={MIN_AREA_PERCENT}
        max={MAX_AREA_PERCENT}
        defaultValue={DEFAULT_LAYOUT_VIEW[key]}
        onPreview={(percent) => setPreview((p) => ({ ...p, [key]: percent }))}
        onCommit={(percent) => {
          setPreview((p) => ({ ...p, [key]: undefined }))
          void commitAreaRatio(key, percent)
        }}
        onReset={() => void resetAreaRatio(key)}
        disabledReason={splitterLock}
      />
    )
  }
  const startReason = useStockStore((s) => s.startReason)
  const consumeStartReason = useStockStore((s) => s.consumeStartReason)
  const startToast = useCallback(() => consumeStartReason(), [consumeStartReason])
  const [isSearchOpen, setSearchOpen] = useState(false)
  const closeSearch = useCallback(() => setSearchOpen(false), [])

  // ⌘K 종목 검색 · ⌘L 관심종목 · ⌘U 커뮤니티 · ⌘I 종목 정보 · ⌘J 급등락 · ⌘N 연기금종목 · ⌘E 평가금액 · ⌘H 거래내역
  // Esc는 모달·팝오버가 없을 때 패널(나중에 연 것부터) → 서랍 순으로 닫음
  useEffect(() => {
    if (user === null) return undefined
    const onKey = (e: KeyboardEvent) => {
      const key = e.key.toLowerCase()
      if (e.metaKey || e.ctrlKey) {
        const shortcuts: Record<string, () => void> = {
          k: () => setSearchOpen(true),
          l: () => useDrawersStore.getState().toggle('watchlist'),
          u: () => useCommunityStore.getState().toggleForCurrent(),
          i: () => useDrawersStore.getState().toggle('stockInfo'),
          j: () => useDrawersStore.getState().toggle('movers'),
          n: () => useAppModalsStore.getState().open('pension'),
          e: () => usePanelsStore.getState().toggle('portfolio'),
          h: () => usePanelsStore.getState().toggle('history'),
        }
        const action = shortcuts[key]
        if (action !== undefined) {
          e.preventDefault()
          action()
        }
        return
      }
      // 패널은 role=dialog이므로 모달과 구분해 판별함(패널은 Esc의 대상이지 Esc를 막는 쪽이 아님)
      const isBlocked =
        document.querySelector('[role="dialog"]:not(.panel), [role="alertdialog"]') !== null
      if (e.key === 'Escape' && !isBlocked) {
        if (!usePanelsStore.getState().closeTopmost()) useDrawersStore.getState().closeTopmost()
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [user])
  // 로그아웃하면 서랍·패널·모달도 닫음
  useEffect(() => {
    if (user === null) {
      useDrawersStore.getState().reset()
      useCommunityStore.getState().reset()
      usePanelsStore.getState().reset()
      useAppModalsStore.getState().reset()
      useStockInfoViewStore.getState().reset()
    }
  }, [user])
  const activeAppModal = useAppModalsStore((s) => s.active)
  // 조회 제한 모드(토스 키 없음): 차트·가격은 빈 상태 + 안내, 주문 영역은 버튼만 남기고 같은 안내
  const restricted = isRestricted(user)
  const isPortfolioOpen = useIsPanelOpen('portfolio')
  const isHistoryOpen = useIsPanelOpen('history')
  const isWatchlistOpen = useIsDrawerOpen('watchlist')
  const isMoversOpen = useIsDrawerOpen('movers')
  const isCommunityOpen = useIsDrawerOpen('community')
  const isStockInfoOpen = useIsDrawerOpen('stockInfo')
  const rightWidth = useOpenWidth('right')

  // 세션이 만료되거나 401로 끝나면 main이 알림. 로그아웃과 같이 화면 상태를 비워 로그인 모달로 돌아감
  useEffect(
    () =>
      window.stockholm.session.onEnded(() => {
        signOut()
        queryClient.clear()
      }),
    [signOut, queryClient],
  )

  // 마법사 폭(1100)에서 메인으로 넘어오면 창을 넓힘
  useEffect(() => {
    void window.stockholm.app.expandForMain()
  }, [])

  async function logout() {
    // 화면 상태를 먼저 비우고 나서 모달을 띄움. 흐려진 배경에 직전 사용자의 숫자가 남지 않게
    signOut()
    queryClient.clear()
    await sessionApi(localClient)
      .logout()
      .catch(() => undefined)
    await window.stockholm.session.clear()
  }

  // 로그인 모달은 aria-hidden인 셸 밖에 두어 보조 기술과 테스트가 찾을 수 있게 함
  return (
    <>
      <div className="shell" aria-hidden={user === null}>
        <TopBar user={user} onLogout={() => void logout()} onSearch={() => setSearchOpen(true)} />
        <main className="workspace">
          {/* 왼쪽 두 서랍은 |커뮤니티|관심종목|Main| 순서로 놓임 */}
          {user !== null && isCommunityOpen && <CommunityDrawer />}
          {user !== null && isWatchlistOpen && <WatchlistDrawer />}
          {/* 서랍은 네 영역을 덮지 않고 밀어냄: 오른쪽 서랍만큼 네 영역을 왼쪽으로 보내 그 끝이 창 밖으로 나감 */}
          <div className="main-stage" style={{ marginLeft: `-${rightWidth}%` }}>
            <div
              className="four-areas"
              style={{
                gridTemplateColumns: `${ratio('leftColumn')}fr 1px ${100 - ratio('leftColumn')}fr`,
              }}
            >
              <div
                className="column"
                style={{
                  gridTemplateRows: `${ratio('leftChart')}fr 1px ${100 - ratio('leftChart')}fr`,
                }}
              >
                <section className="area chart" aria-label="차트">
                  {user !== null && (restricted ? <RestrictedNotice /> : <ChartArea />)}
                </section>
                {splitter('leftChart', 'horizontal', '차트·주문 구분선')}
                <section className="area order" aria-label="매수·매도">
                  {user !== null && <OrderArea />}
                </section>
              </div>
              {splitter('leftColumn', 'vertical', '좌우 구분선')}
              <div
                className="column"
                style={{
                  gridTemplateRows: `${ratio('rightPrice')}fr 1px ${100 - ratio('rightPrice')}fr`,
                }}
              >
                <section className="area price" aria-label="가격">
                  {user !== null && (restricted ? <RestrictedNotice /> : <PriceArea />)}
                </section>
                {splitter('rightPrice', 'horizontal', '가격·토론 구분선')}
                <section className="area debate" aria-label="토론">
                  {user !== null && <OverviewArea />}
                </section>
              </div>
            </div>
            {/* 패널은 서랍을 밀지 않고 네 영역 위에 떠 있음(왼쪽 40% · 오른쪽 60%) */}
            {user !== null && isPortfolioOpen && <PortfolioPanel />}
            {user !== null && isHistoryOpen && <HistoryPanel />}
          </div>
          {/* 오른쪽 두 서랍은 |Main|종목 정보|급등락| 순서로 놓임 */}
          {user !== null && isStockInfoOpen && <StockInfoDrawer />}
          {user !== null && isMoversOpen && <MoversDrawer />}
        </main>
        <StatusBar />
      </div>
      {/* 조회 제한 모드에서는 시세 REST 폴링도 돌리지 않음 */}
      {user !== null && !restricted && <PollingFallbackAgent />}
      {user !== null && <NotificationToasts />}
      {user === null && <LoginModal />}
      {user !== null && isSearchOpen && <SearchPopover onClose={closeSearch} />}
      {user !== null && activeAppModal === 'tossKey' && <TossKeyModal user={user} />}
      {user !== null && activeAppModal === 'asset' && <AssetModal user={user} />}
      {user !== null && activeAppModal === 'pension' && <PensionModal />}
      {user !== null && activeAppModal === 'profile' && <ProfileModal user={user} />}
      {user !== null && activeAppModal === 'notifications' && <NotificationsModal user={user} />}
      {user !== null && activeAppModal === 'admin' && user.role === 'ADMIN' && (
        <AdminModal user={user} />
      )}
      {user !== null && startReason !== null && START_TOASTS[startReason] !== undefined && (
        <Toast message={START_TOASTS[startReason] ?? ''} onDone={startToast} />
      )}
    </>
  )
}
