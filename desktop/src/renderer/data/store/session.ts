import { create } from 'zustand'
import type { ApiUser } from '@renderer/generated/api-user'

interface SessionState {
  readonly user: ApiUser | null
  /** 로그인·로그아웃마다 올라감. 늦게 온 응답이 다른 사용자의 화면을 덮지 않게 요청 때의 세대와 비교함. */
  readonly generation: number
  signIn(user: ApiUser): void
  signOut(): void
  /** 요청을 보낸 세대와 같을 때만 사용자 요약을 갱신함(프로필 저장·역할 변경 뒤). */
  applyIfCurrent(generation: number, user: ApiUser): boolean
}

/** 로그인한 사용자. 로그아웃하면 화면 상태를 먼저 비운 뒤 모달을 띄우기 위해 여기부터 비움. */
export const useSessionStore = create<SessionState>((set, get) => ({
  user: null,
  generation: 0,
  signIn: (user) => set((state) => ({ user, generation: state.generation + 1 })),
  signOut: () => set((state) => ({ user: null, generation: state.generation + 1 })),
  applyIfCurrent: (generation, user) => {
    const state = get()
    if (state.generation !== generation || state.user?.userId !== user.userId) return false
    set({ user })
    return true
  },
}))

/** 토스 키를 건너뛴(또는 아직 없는) 사용자는 조회 제한 모드: 시세·차트·계좌·주문이 꺼짐(F19). */
export function isRestricted(user: ApiUser | null): boolean {
  return user !== null && user.tossKeyDecision !== 'REGISTERED'
}

export function useIsRestricted(): boolean {
  return useSessionStore((s) => isRestricted(s.user))
}
