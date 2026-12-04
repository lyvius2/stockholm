import { create } from 'zustand'

export type StockInfoTab = 'financials' | 'dividends' | 'industry' | 'peers' | 'disclosures'

interface StockInfoViewState {
  /** 종목 정보 서랍이 보이는 탭. 종목을 바꾸거나 서랍을 닫았다 열어도 그대로임. */
  readonly tab: StockInfoTab
  show(tab: StockInfoTab): void
  reset(): void
}

/**
 * 종목 정보 서랍의 탭.
 * 서랍 밖(알림 등)에서도 특정 탭을 열 수 있게 서랍 안의 상태로 두지 않음.
 */
export const useStockInfoViewStore = create<StockInfoViewState>((set) => ({
  tab: 'financials',
  show: (tab) => set({ tab }),
  reset: () => set({ tab: 'financials' }),
}))
