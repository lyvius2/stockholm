import { create } from 'zustand'
import { closeOtherModals, registerModalCloser } from './modalExclusion'

/** 사용자 메뉴에서 여는 모달들(F16·F21), 조회 제한 모드의 토스 키 등록 모달(F19), 연기금종목 모달(F13). */
export type AppModalKind = 'asset' | 'profile' | 'notifications' | 'admin' | 'tossKey' | 'pension'

interface AppModalsState {
  readonly active: AppModalKind | null
  /** 열리는 순간 다른 모달(주문·정정·취소 포함)은 닫힘. */
  open(kind: AppModalKind): void
  close(): void
  reset(): void
}

const OWNER = 'appModals'

export const useAppModalsStore = create<AppModalsState>((set) => ({
  active: null,
  open: (kind) => {
    closeOtherModals(OWNER)
    set({ active: kind })
  },
  close: () => set({ active: null }),
  reset: () => set({ active: null }),
}))

registerModalCloser(OWNER, () => useAppModalsStore.getState().close())

export function useIsAppModalOpen(kind: AppModalKind): boolean {
  return useAppModalsStore((s) => s.active === kind)
}
