import { useState } from 'react'
import type { ApiUser } from '@renderer/generated/api-user'
import { useAppModalsStore } from '@renderer/data/store/appModals'
import { useCommunityStore } from '@renderer/data/store/community'
import { useDrawersStore } from '@renderer/data/store/drawers'
import { usePanelsStore } from '@renderer/data/store/panels'
import { useStockStore } from '@renderer/data/store/stock'
import { BrokerAccessBanner } from '@renderer/features/brokerAccess/BrokerAccessBanner'
import { NotificationBell } from '@renderer/features/notifications/NotificationBell'
import { MarketSessionChips } from '@renderer/features/session/MarketSessionChips'
import { IndexTicker } from '@renderer/features/ticker/IndexTicker'
import { RESTRICTED_BANNER_TEXT, isRestricted } from '@renderer/features/restricted/restrictedMode'

interface TopBarProps {
  readonly user: ApiUser | null
  readonly onLogout: () => void
  readonly onSearch: () => void
}

/** 두 줄 상단 바 골격. 1행: 브랜드 · 지수 티커 · 서랍 버튼 / 2행: 종목 · 패널 버튼 · 장 상태 · 사용자. */
export function TopBar({ user, onLogout, onSearch }: TopBarProps) {
  const [menuOpen, setMenuOpen] = useState(false)
  const symbol = useStockStore((s) => s.current)
  const summary = useStockStore((s) => s.summary)
  const symbolLabel =
    symbol === null ? '종목 선택' : `${summary?.name ?? symbol.code} · ${symbol.code}`
  const openDrawers = useDrawersStore((s) => s.open)
  const toggleDrawer = useDrawersStore((s) => s.toggle)
  const isWatchlistOpen = openDrawers.includes('watchlist')
  const isMoversOpen = openDrawers.includes('movers')
  const isCommunityOpen = openDrawers.includes('community')
  const toggleCommunity = useCommunityStore((s) => s.toggleForCurrent)
  const openAppModal = useAppModalsStore((s) => s.open)
  const closeAppModal = useAppModalsStore((s) => s.close)
  const isPensionOpen = useAppModalsStore((s) => s.active === 'pension')
  const openPanels = usePanelsStore((s) => s.open)
  const togglePanel = usePanelsStore((s) => s.toggle)
  const isPortfolioOpen = openPanels.includes('portfolio')
  const isHistoryOpen = openPanels.includes('history')
  return (
    <header className="topbar">
      <div className="topbar-row">
        <span className="brand">Stockholm</span>
        {user === null ? (
          <span className="ticker" aria-label="지수 티커">
            지수 —
          </span>
        ) : (
          <IndexTicker />
        )}
        <span className="spacer" />
        <button
          type="button"
          aria-pressed={isWatchlistOpen}
          className={isWatchlistOpen ? 'active' : undefined}
          disabled={user === null}
          onClick={() => toggleDrawer('watchlist')}
        >
          ☰ 관심종목
        </button>
        <button
          type="button"
          aria-pressed={isPensionOpen}
          className={isPensionOpen ? 'active' : undefined}
          disabled={user === null}
          onClick={() => (isPensionOpen ? closeAppModal() : openAppModal('pension'))}
        >
          🏛️ 연기금종목
        </button>
        <button
          type="button"
          aria-pressed={isMoversOpen}
          className={isMoversOpen ? 'active' : undefined}
          disabled={user === null}
          onClick={() => toggleDrawer('movers')}
        >
          ⚡ 실시간 급등락
        </button>
        <button type="button" className="danger">
          전체 정지
        </button>
      </div>
      <div className="topbar-row">
        <button type="button" className="symbol" aria-label="종목 선택" onClick={onSearch}>
          {symbolLabel}
        </button>
        <button
          type="button"
          aria-pressed={isCommunityOpen}
          className={isCommunityOpen ? 'active' : undefined}
          disabled={user === null}
          onClick={toggleCommunity}
        >
          💬 커뮤니티
        </button>
        <button
          type="button"
          aria-pressed={isPortfolioOpen}
          className={isPortfolioOpen ? 'active' : undefined}
          disabled={user === null}
          onClick={() => togglePanel('portfolio')}
        >
          💰 보유주식 평가금액
        </button>
        <button
          type="button"
          aria-pressed={isHistoryOpen}
          className={isHistoryOpen ? 'active' : undefined}
          disabled={user === null}
          onClick={() => togglePanel('history')}
        >
          📒 거래내역
        </button>
        <span className="spacer" />
        <MarketSessionChips isActive={user !== null} />
        <span className="chip">자동화 꺼짐</span>
        {user !== null && <NotificationBell />}
        {user !== null && (
          <div className="user-menu">
            <button
              type="button"
              aria-haspopup="menu"
              aria-expanded={menuOpen}
              onClick={() => setMenuOpen((v) => !v)}
            >
              👤 {user.displayName}
            </button>
            {menuOpen && (
              <ul role="menu">
                <li>
                  <button
                    type="button"
                    role="menuitem"
                    className="link"
                    onClick={() => {
                      setMenuOpen(false)
                      openAppModal('asset')
                    }}
                  >
                    💰 자산 조회
                  </button>
                </li>
                <li>
                  <button
                    type="button"
                    role="menuitem"
                    className="link"
                    onClick={() => {
                      setMenuOpen(false)
                      openAppModal('profile')
                    }}
                  >
                    👤 회원정보 변경
                  </button>
                </li>
                <li>
                  <button
                    type="button"
                    role="menuitem"
                    className="link"
                    onClick={() => {
                      setMenuOpen(false)
                      openAppModal('notifications')
                    }}
                  >
                    🔔 알림 설정
                  </button>
                </li>
                {user.role === 'ADMIN' && (
                  <li>
                    <button
                      type="button"
                      role="menuitem"
                      className="link"
                      onClick={() => {
                        setMenuOpen(false)
                        openAppModal('admin')
                      }}
                    >
                      👥 회원 관리 · 공유 키
                    </button>
                  </li>
                )}
                <li>
                  <button type="button" role="menuitem" className="link" onClick={onLogout}>
                    ⏏ 로그아웃
                  </button>
                </li>
              </ul>
            )}
          </div>
        )}
      </div>
      {isRestricted(user) && (
        <div className="topbar-row restricted-banner" role="alert">
          <span>{RESTRICTED_BANNER_TEXT}</span>
          <button type="button" className="link" onClick={() => openAppModal('tossKey')}>
            지금 등록
          </button>
        </div>
      )}
      {user !== null && !isRestricted(user) && <BrokerAccessBanner />}
    </header>
  )
}
