import { create } from 'zustand'
import { useLayoutViewStore } from './layoutView'

/** 서랍 네 개. 왼쪽 둘(커뮤니티·관심종목)과 오른쪽 둘(종목 정보·급등락). */
export type DrawerKind = 'community' | 'watchlist' | 'stockInfo' | 'movers'
export type DrawerSide = 'left' | 'right'

export const DRAWER_SIDE: Record<DrawerKind, DrawerSide> = {
  community: 'left',
  watchlist: 'left',
  stockInfo: 'right',
  movers: 'right',
}

interface DrawersState {
  /** 열린 서랍. 나중에 연 것이 뒤에 옴(Esc 는 뒤에서부터 닫음). */
  readonly open: readonly DrawerKind[]
  /** 끄는 동안의 폭(%). 배치 계산도 이것을 먼저 봐야 경계가 포인터를 따라감. */
  readonly previewWidths: Readonly<Partial<Record<DrawerKind, number>>>
  /** 한쪽을 열면 반대쪽은 모두 닫힘(좌우 배타). 같은 쪽은 겹쳐 열림. */
  openDrawer(kind: DrawerKind): void
  closeDrawer(kind: DrawerKind): void
  toggle(kind: DrawerKind): void
  /** 가장 나중에 연 서랍 하나를 닫음. 열린 것이 없으면 false. */
  closeTopmost(): boolean
  closeAll(): void
  setPreviewWidth(kind: DrawerKind, percent: number | null): void
  reset(): void
}

/**
 * 서랍의 열림 상태(11.3 서랍 규칙). 폭은 사용자 설정(layoutView)에 있음.
 */
export const useDrawersStore = create<DrawersState>((set, get) => ({
  open: [],
  previewWidths: {},
  openDrawer: (kind) =>
    set((state) => {
      if (state.open.includes(kind)) return state
      const sameSide = state.open.filter((k) => DRAWER_SIDE[k] === DRAWER_SIDE[kind])
      return { open: [...sameSide, kind] }
    }),
  closeDrawer: (kind) => set((state) => ({ open: state.open.filter((k) => k !== kind) })),
  toggle: (kind) => {
    if (get().open.includes(kind)) get().closeDrawer(kind)
    else get().openDrawer(kind)
  },
  closeTopmost: () => {
    const { open } = get()
    if (open.length === 0) return false
    set({ open: open.slice(0, -1) })
    return true
  },
  closeAll: () => set({ open: [] }),
  setPreviewWidth: (kind, percent) =>
    set((state) => {
      const previewWidths = { ...state.previewWidths }
      if (percent === null) delete previewWidths[kind]
      else previewWidths[kind] = percent
      return { previewWidths }
    }),
  reset: () => set({ open: [], previewWidths: {} }),
}))

export function useIsDrawerOpen(kind: DrawerKind): boolean {
  return useDrawersStore((s) => s.open.includes(kind))
}

/** 그 쪽에 열린 서랍들의 폭 합(%). 네 영역을 얼마나 밀어낼지 정함. */
export function useOpenWidth(side: DrawerSide): number {
  const open = useDrawersStore((s) => s.open)
  const previews = useDrawersStore((s) => s.previewWidths)
  const widths = useLayoutViewStore((s) => s.view.drawers)
  return open
    .filter((k) => DRAWER_SIDE[k] === side)
    .reduce((sum, k) => sum + (previews[k] ?? widths[k]), 0)
}
