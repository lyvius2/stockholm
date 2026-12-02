import { create } from 'zustand'
import type { StreamSymbol } from '../stream/MarketStream'
import { useDrawersStore } from './drawers'

interface CommunityState {
  /** 종목 행의 💬로 고른 종목. null이면 네 영역이 보는 종목을 따라감. */
  readonly target: StreamSymbol | null
  /** 네 영역은 그대로 두고 그 종목의 커뮤니티 서랍을 엶. */
  openFor(symbol: StreamSymbol): void
  /** 상단 바 버튼·단축키: 네 영역의 종목으로 여닫음. */
  toggleForCurrent(): void
  reset(): void
}

/** 커뮤니티 서랍이 어느 종목을 보일지. 열림 상태 자체는 서랍 스토어에 있음. */
export const useCommunityStore = create<CommunityState>((set) => ({
  target: null,
  openFor: (symbol) => {
    set({ target: symbol })
    useDrawersStore.getState().openDrawer('community')
  },
  toggleForCurrent: () => {
    set({ target: null })
    useDrawersStore.getState().toggle('community')
  },
  reset: () => set({ target: null }),
}))
