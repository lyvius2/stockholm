import { create } from 'zustand'

/** 메인 영역 위에 뜨는 패널 둘: 보유주식 평가금액(왼쪽 40%)·거래내역(오른쪽 60%). */
export type PanelKind = 'portfolio' | 'history'

interface PanelsState {
  /** 열린 패널. 나중에 연 것이 뒤에 놓임(Esc는 뒤에서부터 닫음). 둘은 나란히 열리며 서로를 닫지 않음. */
  readonly open: readonly PanelKind[]
  openPanel(kind: PanelKind): void
  closePanel(kind: PanelKind): void
  toggle(kind: PanelKind): void
  /** 가장 나중에 연 패널 하나를 닫음. 열린 것이 없으면 false. */
  closeTopmost(): boolean
  reset(): void
}

/** 패널 열림 상태. 저장하지 않으며 로그아웃하면 닫힘. */
export const usePanelsStore = create<PanelsState>((set, get) => ({
  open: [],
  openPanel: (kind) =>
    set((state) => (state.open.includes(kind) ? state : { open: [...state.open, kind] })),
  closePanel: (kind) => set((state) => ({ open: state.open.filter((k) => k !== kind) })),
  toggle: (kind) => {
    if (get().open.includes(kind)) get().closePanel(kind)
    else get().openPanel(kind)
  },
  closeTopmost: () => {
    const { open } = get()
    if (open.length === 0) return false
    set({ open: open.slice(0, -1) })
    return true
  },
  reset: () => set({ open: [] }),
}))

export function useIsPanelOpen(kind: PanelKind): boolean {
  return usePanelsStore((s) => s.open.includes(kind))
}
