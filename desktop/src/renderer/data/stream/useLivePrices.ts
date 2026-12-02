import type {
  StreamLiveCandle,
  StreamOrderBook,
  StreamQuote,
} from '@renderer/generated/stream-server-message'
import type { StreamSymbol } from './MarketStream'
import { usePollStore } from './pollStore'
import { symbolKey, useStreamStore } from './store'
import { useIsFeedDelayed } from './useMarketStream'

export interface LiveQuote {
  readonly quote: StreamQuote | undefined
  /** 스트림이 끊겼거나 이 종목의 구독이 거절돼 폴링 중. */
  readonly isDelayed: boolean
  /**
   * 값이 지금 것이라 믿을 수 있는지. 스트림으로 받았거나 폴링으로 방금 받은 값이면 true.
   * 스트림 값이 오기 전에 REST로 한 번 받아 둔 값은 표시만 하고 false로 둠(즉시 주문에 쓰지 않음).
   */
  readonly isFresh: boolean
}

/**
 * 가격 영역과 주문 모달이 같이 쓰는 현재가.
 * 스트림이 정상이면 스트림 값, 지연이면 폴링 값(없으면 옛 스트림 값이되 isFresh=false).
 */
export function useLiveQuote(symbol: StreamSymbol): LiveQuote {
  const key = symbolKey(symbol)
  const streamed = useStreamStore((state) => state.quotes[key])
  const polled = usePollStore((state) => state.polled[key]?.quote ?? null)
  const isDelayed = useIsFeedDelayed(symbol)
  const seeded = usePollStore((state) => state.seeded[key]?.quote ?? null)
  if (!isDelayed) {
    const seed =
      seeded === null
        ? undefined
        : { last: seeded.last, asOf: seeded.asOf, change: seeded.change ?? null }
    return { quote: streamed ?? seed, isDelayed: false, isFresh: streamed !== undefined }
  }
  if (polled !== null)
    return {
      quote: { last: polled.last, asOf: polled.asOf, change: polled.change ?? null },
      isDelayed: true,
      isFresh: true,
    }
  return { quote: streamed, isDelayed: true, isFresh: false }
}

export function useLiveOrderBook(symbol: StreamSymbol): StreamOrderBook | undefined {
  const key = symbolKey(symbol)
  const streamed = useStreamStore((state) => state.orderBooks[key])
  const polled = usePollStore((state) => state.polled[key]?.orderBook ?? null)
  const isDelayed = useIsFeedDelayed(symbol)
  const seeded = usePollStore((state) => state.seeded[key]?.orderBook ?? null)
  if (!isDelayed && streamed === undefined && seeded !== null)
    return { asks: seeded.asks, bids: seeded.bids, asOf: seeded.asOf }
  if (!isDelayed || polled === null) return streamed
  return { asks: polled.asks, bids: polled.bids, asOf: polled.asOf }
}

const NO_MINUTES: Readonly<Record<string, StreamLiveCandle>> = {}

/**
 * 받아 둔 진행 1분봉들(분 → 마지막 값).
 * 체결이 빠질 수 있는 근사값이며 스트림이 지연이면 비어 있음(옛 봉을 지금 것처럼 그리지 않음).
 */
export function useLiveMinutes(symbol: StreamSymbol): Readonly<Record<string, StreamLiveCandle>> {
  const key = symbolKey(symbol)
  const minutes = useStreamStore((state) => state.liveMinutes[key])
  const isDelayed = useIsFeedDelayed(symbol)
  return isDelayed ? NO_MINUTES : (minutes ?? NO_MINUTES)
}
