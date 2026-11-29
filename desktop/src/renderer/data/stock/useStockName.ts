import { useQuery } from '@tanstack/react-query'
import { marketApi } from '../api/market'
import { localClient } from '../client/LocalClient'
import type { StreamSymbol } from '../stream/MarketStream'

/**
 * 종목 마스터의 이름. 한 번 받으면 세션 동안 캐시하고, 없으면 코드를 대신 표시함.
 * 마스터 동기화 전이라 실패했으면 30초마다 다시 물음.
 */
const NAME_RETRY_MS = 30_000

export function useStockName(symbol: StreamSymbol): string {
  const summary = useQuery({
    queryKey: ['stocks', 'summary', symbol.market, symbol.code] as const,
    queryFn: () => marketApi(localClient).findStock(symbol),
    staleTime: Infinity,
    retry: false,
    refetchInterval: (query) => (query.state.status === 'error' ? NAME_RETRY_MS : false),
  })
  return summary.data?.name ?? symbol.code
}
