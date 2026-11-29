import { useEffect } from 'react'
import { marketApi } from '@renderer/data/api/market'
import { localClient } from '@renderer/data/client/LocalClient'
import { useStockStore } from '@renderer/data/store/stock'
import { usePollStore } from '@renderer/data/stream/pollStore'
import { symbolKey, useStreamStore } from '@renderer/data/stream/store'
import { useIsFeedDelayed } from '@renderer/data/stream/useMarketStream'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import { usePollingFallback } from './usePollingFallback'

/**
 * 셸에 하나만 배치함.
 * 현재 종목의 스트림이 지연이면 REST 폴링을 돌려 폴링 store에 넣고, 돌아오면 비움.
 * 스트림이 살아 있어도 아직 체결·호가가 오지 않았으면(휴장·한산한 종목) REST로 한 번 받아 채움.
 * 화면은 폴링을 직접 하지 않고 useLiveQuote·useLiveOrderBook으로 읽음.
 */
export function PollingFallbackAgent() {
  const symbol = useStockStore((s) => s.current)
  if (symbol === null) return null
  return <PollingOf symbol={symbol} />
}

function PollingOf({ symbol }: { readonly symbol: StreamSymbol }) {
  const isDelayed = useIsFeedDelayed(symbol)
  const polled = usePollingFallback(symbol, isDelayed)
  const key = symbolKey(symbol)
  useEffect(() => {
    if (isDelayed) usePollStore.getState().setPolled(key, polled)
    else usePollStore.getState().clear()
  }, [key, isDelayed, polled])
  const isQuoteMissing = useStreamStore((state) => state.quotes[key] === undefined)
  const isBookMissing = useStreamStore((state) => state.orderBooks[key] === undefined)
  const needsSeed = !isDelayed && (isQuoteMissing || isBookMissing)
  useEffect(() => {
    if (!needsSeed) return undefined
    let isStopped = false
    const api = marketApi(localClient)
    // 한쪽이 실패해도 다른 쪽은 채움. 실패한 값은 비워 두고 스트림을 기다림
    void Promise.all([
      api.quote(symbol).catch(() => null),
      api.orderBook(symbol).catch(() => null),
    ]).then(([quote, orderBook]) => {
      if (!isStopped) usePollStore.getState().setSeeded(key, { quote, orderBook })
    })
    return () => {
      isStopped = true
    }
  }, [key, symbol, needsSeed])
  return null
}
