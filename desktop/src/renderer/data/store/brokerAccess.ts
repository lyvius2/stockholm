import { create } from 'zustand'
import { useSessionStore } from './session'

/** 데몬이 토스의 접속 거부(키·허용 IP 문제)를 알릴 때 쓰는 오류 코드. */
export const BROKER_ACCESS_DENIED = 'BrokerAccessDeniedException'

interface BrokerAccessState {
  /** 토스가 접속을 거부했다는 데몬의 안내. 거부가 없으면 null. */
  readonly denialMessage: string | null
  readonly deniedPaths: ReadonlySet<string>
  noteDenied(path: string, message: string): void
  /** 거부됐던 경로가 다시 성공하면 거부가 풀린 것으로 보고 안내를 내림. */
  noteSucceeded(path: string): void
  reset(): void
}

const NO_PATHS: ReadonlySet<string> = new Set()

/**
 * 토스 접속 거부 상태.
 * 차트·시세·계좌가 한꺼번에 비는 원인을 화면 한곳(상단 배너)에서 알리기 위해 모음.
 */
export const useBrokerAccessStore = create<BrokerAccessState>((set, get) => ({
  denialMessage: null,
  deniedPaths: NO_PATHS,
  noteDenied: (path, message) =>
    set((state) => ({
      denialMessage: message,
      deniedPaths: new Set(state.deniedPaths).add(path),
    })),
  noteSucceeded: (path) => {
    if (get().deniedPaths.has(path)) get().reset()
  },
  reset: () => set({ denialMessage: null, deniedPaths: NO_PATHS }),
}))

// 토스 키는 사용자마다 달라 앞 사용자의 거부 안내를 다음 사용자에게 보이지 않음
useSessionStore.subscribe((state, previous) => {
  if (state.generation !== previous.generation) useBrokerAccessStore.getState().reset()
})
