import type { ReactNode } from 'react'
import { useEffect, useRef, useState } from 'react'
import { useAppModalsStore, type AppModalKind } from '@renderer/data/store/appModals'

interface AppModalProps {
  readonly kind: AppModalKind
  readonly title: string
  readonly subtitle?: ReactNode
  readonly children: ReactNode
}

// 모달 위치는 앱 실행 중에만 기억함(설계: 재시작 시 초기화)
const positions = new Map<AppModalKind, { x: number; y: number }>()

/**
 * 사용자 메뉴 모달의 틀(F16·F21): 폭 760, 바깥 흐림 없음, 테두리 강조색 발광, 제목 바 드래그.
 * Esc 로 닫히지만 안에 확인 창(alertdialog)이 떠 있으면 그것이 먼저임.
 */
export function AppModal({ kind, title, subtitle, children }: AppModalProps) {
  const close = useAppModalsStore((s) => s.close)
  const [offset, setOffset] = useState(() => positions.get(kind) ?? { x: 0, y: 0 })
  const dragRef = useRef<{ startX: number; startY: number; x: number; y: number } | null>(null)

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key !== 'Escape') return
      if (document.querySelector('[role="alertdialog"]') !== null) return
      close()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [close])

  function startDrag(e: React.PointerEvent<HTMLElement>) {
    if ((e.target as HTMLElement).closest('button, input, select, a') !== null) return
    dragRef.current = { startX: e.clientX, startY: e.clientY, x: offset.x, y: offset.y }
    e.currentTarget.setPointerCapture(e.pointerId)
  }
  function drag(e: React.PointerEvent<HTMLElement>) {
    const d = dragRef.current
    if (d === null) return
    const next = { x: d.x + (e.clientX - d.startX), y: d.y + (e.clientY - d.startY) }
    setOffset(next)
    positions.set(kind, next)
  }
  function endDrag() {
    dragRef.current = null
  }

  return (
    <section
      className="app-modal"
      role="dialog"
      aria-label={title}
      data-kind={kind}
      style={{ transform: `translate(calc(-50% + ${offset.x}px), calc(-50% + ${offset.y}px))` }}
    >
      <header
        className="app-modal-title"
        onPointerDown={startDrag}
        onPointerMove={drag}
        onPointerUp={endDrag}
        onPointerCancel={endDrag}
      >
        <b>{title}</b>
        {subtitle !== undefined && <span className="small">{subtitle}</span>}
        <span className="spacer" />
        <button type="button" className="link" aria-label="닫기" title="닫기 (Esc)" onClick={close}>
          ✕
        </button>
      </header>
      <div className="app-modal-body">{children}</div>
    </section>
  )
}

/** 모달 안 세로 탭. */
export function VerticalTabs<T extends string>({
  tabs,
  active,
  onSelect,
}: {
  readonly tabs: ReadonlyArray<{ readonly id: T; readonly label: string }>
  readonly active: T
  readonly onSelect: (id: T) => void
}) {
  return (
    <nav className="vtabs" role="tablist" aria-orientation="vertical">
      {tabs.map((tab) => (
        <button
          key={tab.id}
          type="button"
          role="tab"
          aria-selected={active === tab.id}
          onClick={() => onSelect(tab.id)}
        >
          {tab.label}
        </button>
      ))}
    </nav>
  )
}
