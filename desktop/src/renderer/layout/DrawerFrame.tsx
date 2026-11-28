import type { ReactNode } from 'react'
import { useRef } from 'react'
import { DRAWER_SIDE, useDrawersStore, type DrawerKind } from '@renderer/data/store/drawers'
import {
  DEFAULT_LAYOUT_VIEW,
  MAX_DRAWER_PERCENT,
  MIN_DRAWER_PERCENT,
  clampDrawer,
  commitDrawerWidth,
  resetDrawerWidth,
  useDrawerWidth,
  useLayoutViewStore,
} from '@renderer/data/store/layoutView'

interface DrawerFrameProps {
  readonly kind: DrawerKind
  readonly title: ReactNode
  readonly subtitle?: ReactNode
  readonly children: ReactNode
  readonly footer?: ReactNode
}

/**
 * 서랍 한 개의 틀: 제목 줄(✕) · 내용 · 바닥 줄 · 폭 조절 구분선.
 * 폭은 작업 영역의 %이고 구분선을 끌어 15~50%로 바꾸며 더블클릭하면 기본값으로 돌아감.
 * 끄는 동안은 미리보기로 그리고 놓을 때 한 번만 사용자 설정에 저장함.
 * 네 영역을 덮지 않고 밀어내는 배치는 MainShell의 작업 영역이 맡음.
 */
export function DrawerFrame({ kind, title, subtitle, children, footer }: DrawerFrameProps) {
  const savedWidth = useDrawerWidth(kind)
  const previewWidth = useDrawersStore((s) => s.previewWidths[kind])
  const setPreviewWidth = useDrawersStore((s) => s.setPreviewWidth)
  const width = previewWidth ?? savedWidth
  const closeDrawer = useDrawersStore((s) => s.closeDrawer)
  // 설정을 읽기 전에는 저장할 수 없으므로 폭 조절을 잠금. 읽기에 실패했으면 그 사실을 표시함
  const isLoaded = useLayoutViewStore((s) => s.isLoaded)
  const isLoadFailed = useLayoutViewStore((s) => s.isLoadFailed)
  const frameRef = useRef<HTMLElement | null>(null)
  const side = DRAWER_SIDE[kind]

  function startResize(e: React.PointerEvent<HTMLDivElement>) {
    if (!isLoaded) return
    const workspace = frameRef.current?.parentElement
    if (workspace === null || workspace === undefined) return
    const total = workspace.getBoundingClientRect().width
    if (total === 0) return
    const startX = e.clientX
    const startWidth = width
    let latest = startWidth
    const handle = e.currentTarget
    handle.setPointerCapture(e.pointerId)
    const onMove = (move: PointerEvent) => {
      // 왼쪽 서랍은 오른쪽으로 끌수록 넓어지고, 오른쪽 서랍은 반대
      const delta = ((move.clientX - startX) / total) * 100
      latest = clampDrawer(side === 'left' ? startWidth + delta : startWidth - delta)
      setPreviewWidth(kind, latest)
    }
    const onUp = () => {
      handle.removeEventListener('pointermove', onMove)
      handle.removeEventListener('pointerup', onUp)
      handle.removeEventListener('pointercancel', onUp)
      setPreviewWidth(kind, null)
      void commitDrawerWidth(kind, latest)
    }
    handle.addEventListener('pointermove', onMove)
    handle.addEventListener('pointerup', onUp)
    handle.addEventListener('pointercancel', onUp)
  }

  const handle = (
    <div
      className={`drawer-splitter${isLoaded ? '' : ' locked'}`}
      role="separator"
      aria-orientation="vertical"
      aria-label={`${labelOf(kind)} 폭 조절`}
      aria-valuenow={width}
      aria-valuemin={MIN_DRAWER_PERCENT}
      aria-valuemax={MAX_DRAWER_PERCENT}
      aria-disabled={!isLoaded}
      title={
        isLoadFailed
          ? '배치 설정을 읽지 못해 폭을 저장할 수 없습니다'
          : isLoaded
            ? `드래그로 폭을 조절하고, 더블클릭하면 ${DEFAULT_LAYOUT_VIEW.drawers[kind]}%로 돌아갑니다`
            : '배치 설정을 읽는 중입니다'
      }
      onPointerDown={startResize}
      onDoubleClick={() => {
        if (isLoaded) void resetDrawerWidth(kind)
      }}
    />
  )
  return (
    <aside
      ref={frameRef}
      className={`drawer drawer-${side}`}
      data-kind={kind}
      aria-label={labelOf(kind)}
      style={{ flexBasis: `${width}%` }}
    >
      {side === 'right' && handle}
      <div className="drawer-body">
        <header className="drawer-head">
          <b>{title}</b>
          {subtitle !== undefined && <span className="small">{subtitle}</span>}
          <span className="spacer" />
          <button
            type="button"
            className="link"
            aria-label="닫기"
            onClick={() => closeDrawer(kind)}
          >
            ✕
          </button>
        </header>
        <div className="drawer-content">{children}</div>
        {footer !== undefined && <footer className="drawer-foot small">{footer}</footer>}
      </div>
      {side === 'left' && handle}
    </aside>
  )
}

export function labelOf(kind: DrawerKind): string {
  switch (kind) {
    case 'watchlist':
      return '관심종목'
    case 'community':
      return '커뮤니티'
    case 'stockInfo':
      return '종목 정보'
    case 'movers':
      return '실시간 급등락'
  }
}
