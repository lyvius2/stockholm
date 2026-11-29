import { create } from 'zustand'
import type { ApiOrderBook } from '@renderer/generated/api-order-book'
import type { ApiQuote } from '@renderer/generated/api-quote'
import type { SymbolKey } from './store'

export interface PolledPrices {
  readonly quote: ApiQuote | null
  readonly orderBook: ApiOrderBook | null
}

interface PollState {
  /** 스트림이 끊긴 동안 REST로 받은 종목별 최신값. 스트림이 돌아오면 비움. */
  readonly polled: Readonly<Record<SymbolKey, PolledPrices>>
  /**
   * 스트림은 살아 있지만 아직 체결·호가가 오지 않은 종목을 REST로 한 번 받아 둔 값.
   * 휴장 중에는 체결이 오지 않으므로 이 값이 없으면 현재가가 계속 비어 있게 됨.
   */
  readonly seeded: Readonly<Record<SymbolKey, PolledPrices>>
  setPolled(key: SymbolKey, prices: PolledPrices): void
  /** 지금 보는 종목의 값만 유지함. */
  setSeeded(key: SymbolKey, prices: PolledPrices): void
  clear(): void
  reset(): void
}

/**
 * 폴링 값은 가격 영역이 아니라 한곳(PollingFallbackAgent)이 채우고, 가격 영역·주문 모달이 같이 읽음.
 * 모달이 옛 스트림 값으로 "현재가 즉시" 주문을 내지 않게 하기 위함.
 */
export const usePollStore = create<PollState>((set) => ({
  polled: {},
  seeded: {},
  setPolled: (key, prices) => set((state) => ({ polled: { ...state.polled, [key]: prices } })),
  setSeeded: (key, prices) => set({ seeded: { [key]: prices } }),
  clear: () => set({ polled: {} }),
  reset: () => set({ polled: {}, seeded: {} }),
}))
