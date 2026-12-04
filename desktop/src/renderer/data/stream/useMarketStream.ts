import { useEffect } from 'react'
import { localMarketStream, type MarketStream, type StreamSymbol } from './MarketStream'
import { useNotificationsStore } from '../store/notifications'
import { symbolKey, useStreamStore } from './store'

/**
 * 스트림을 store에 붙임: 받은 묶음과 연결 상태를 반영하고, 보는 종목이 바뀌면 다시 선언함.
 * 돌려주는 함수는 연결을 닫고 store를 비움(로그아웃 뒤 흐려진 배경에 직전 사용자의 시세가 남지 않게).
 */
export function attachMarketStream(stream: MarketStream): () => void {
  const store = useStreamStore
  const offMessages = stream.onMessages((messages) => {
    store.getState().applyMessages(messages)
    // 알림은 시세와 달리 종목 구독과 무관하게 이 사용자에게 오므로 알림 저장소로 따로 넘김
    for (const message of messages)
      if (message.type === 'notification' && message.notification !== undefined)
        useNotificationsStore.getState().arrive(message.notification)
  })
  const offState = stream.onState((state) => store.getState().setConnection(state))
  const offWatched = store.subscribe((state, previous) => {
    if (state.watched !== previous.watched) void stream.subscribe(state.watched)
  })
  void stream.state().then((state) => store.getState().setConnection(state))
  void stream.subscribe(store.getState().watched)
  return () => {
    offMessages()
    offState()
    offWatched()
    void stream.close()
    store.getState().reset()
  }
}

/** 로그인해 있는 동안만 스트림을 열어 유지함. */
export function useMarketStream(isActive: boolean, stream: MarketStream = localMarketStream): void {
  useEffect(() => {
    if (!isActive) return undefined
    return attachMarketStream(stream)
  }, [isActive, stream])
}

export function useQuote(symbol: StreamSymbol) {
  return useStreamStore((state) => state.quotes[symbolKey(symbol)])
}

export function useOrderBook(symbol: StreamSymbol) {
  return useStreamStore((state) => state.orderBooks[symbolKey(symbol)])
}

export function useLiveCandle(symbol: StreamSymbol) {
  return useStreamStore((state) => state.liveCandles[symbolKey(symbol)])
}

export function useIndexTicker() {
  return useStreamStore((state) => state.indexTicker)
}

/**
 * 증권사 시세가 끊겼거나 데몬 연결이 없으면 true. [symbol]을 넘기면 그 종목의 구독이 거절됐거나 한도 밖일 때도 true.
 * 화면은 "지연"을 표시하고 REST 폴링으로 내려감.
 */
export function useIsFeedDelayed(symbol?: StreamSymbol): boolean {
  return useStreamStore((state) => {
    if (state.connection !== 'open' || state.feed?.isLive === false) return true
    if (symbol === undefined) return false
    return (state.feed?.unavailableSymbols ?? []).some(
      (s) => s.market === symbol.market && s.code === symbol.code,
    )
  })
}
