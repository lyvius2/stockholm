import type { ReactNode } from 'react'
import { usePanelsStore, type PanelKind } from '@renderer/data/store/panels'

interface PanelFrameProps {
  readonly kind: PanelKind
  readonly title: ReactNode
  /** 제목 오른쪽, ✕ 왼쪽에 놓이는 탭·칩·버튼. */
  readonly controls?: ReactNode
  readonly children: ReactNode
  readonly footer?: ReactNode
}

const LABEL: Record<PanelKind, string> = { portfolio: '보유주식 평가금액', history: '거래내역' }

/**
 * 메인 영역 위에서 아래로 슬라이딩해 내려오는 패널 틀(F18·F20).
 * 서랍을 밀지 않고 위에 뜨며, 평가금액은 왼쪽 40%·거래내역은 오른쪽 60%이므로 둘이 나란히 열려도 겹치지 않음.
 * z-order는 네 영역 < 패널 < 검색 팝오버·사용자 메뉴 < 모달.
 */
export function PanelFrame({ kind, title, controls, children, footer }: PanelFrameProps) {
  const closePanel = usePanelsStore((s) => s.closePanel)
  return (
    <section className={`panel panel-${kind}`} role="dialog" aria-label={LABEL[kind]}>
      <header className="panel-head">
        <b>{title}</b>
        {controls}
        <span className="spacer" />
        <button
          type="button"
          className="link"
          aria-label="닫기"
          title="닫기 (Esc)"
          onClick={() => closePanel(kind)}
        >
          ✕
        </button>
      </header>
      <div className="panel-body">{children}</div>
      {footer !== undefined && <footer className="panel-foot small">{footer}</footer>}
    </section>
  )
}
