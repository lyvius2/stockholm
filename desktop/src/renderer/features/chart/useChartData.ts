import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useEffect } from 'react'
import type { ApiChart, ApiChartBar, Resolution } from '@renderer/generated/api-chart'
import { marketApi } from '@renderer/data/api/market'
import { localClient } from '@renderer/data/client/LocalClient'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import { useLiveMinutes } from '@renderer/data/stream/useLivePrices'
import { useIsFeedDelayed } from '@renderer/data/stream/useMarketStream'
import {
  SIMPLE_RANGE_REQUESTS,
  isIntraday,
  mergeLiveMinutes,
  visibleBars,
  type RangeRequest,
} from './chartData'

/** 닫힌 봉의 정확한 값은 다시 받아야 함(진행 봉은 근사값). 분봉은 1분, 그 밖은 5분마다. */
export const INTRADAY_REFRESH_MS = 60_000
export const DAILY_REFRESH_MS = 5 * 60_000

export interface ChartData {
  readonly chart: ApiChart | undefined
  /** 그릴 봉: 세션 날짜로 거르고 진행 중인 1분봉을 합친 것. */
  readonly bars: readonly ApiChartBar[]
  readonly isError: boolean
  /** 데몬이 저장된 봉으로 대신 응답했거나 스트림이 끊긴 상태임. */
  readonly isDelayed: boolean
}

export function chartQueryKey(symbol: StreamSymbol, resolution: Resolution, count: number) {
  return ['market', 'chart', symbol.market, symbol.code, resolution, count] as const
}

/** 다른 기간 탭을 봤다가 돌아와도 다시 받지 않고 바로 그리도록 봉을 30분 동안 기억함. */
export const CHART_CACHE_MS = 30 * 60_000

/**
 * 간단 모드에서 한 종목을 열면 미리 받아 두는 기간 탭.
 * 5년·전체는 받을 과거가 길어 누를 때 받음.
 */
export const PREFETCHED_RANGES: readonly RangeRequest[] = [
  SIMPLE_RANGE_REQUESTS.INTRADAY,
  SIMPLE_RANGE_REQUESTS.DAY_1,
  SIMPLE_RANGE_REQUESTS.WEEK_1,
  SIMPLE_RANGE_REQUESTS.MONTH_3,
  SIMPLE_RANGE_REQUESTS.YEAR_1,
]

function refreshMsOf(resolution: Resolution): number {
  return isIntraday(resolution) ? INTRADAY_REFRESH_MS : DAILY_REFRESH_MS
}

/** 화면 조회와 미리 받기가 같은 캐시 항목을 쓰도록 조회 조건을 한곳에서 만듦. */
function chartQueryOptions(symbol: StreamSymbol, request: RangeRequest) {
  return {
    queryKey: chartQueryKey(symbol, request.resolution, request.count),
    queryFn: () =>
      marketApi(localClient).chart({
        symbol,
        resolution: request.resolution,
        count: request.count,
      }),
    // 갱신 주기 안에 받은 봉은 새것으로 보아 탭을 오갈 때 다시 받지 않음(진행 봉은 스트림이 채움)
    staleTime: refreshMsOf(request.resolution),
    gcTime: CHART_CACHE_MS,
  }
}

/** 한 종목·한 기간의 차트. 조회 결과에 스트림의 진행 봉들을 얹어 마지막 봉이 체결마다 움직이게 함. */
export function useChartData(symbol: StreamSymbol, request: RangeRequest): ChartData {
  const query = useQuery({
    ...chartQueryOptions(symbol, request),
    refetchInterval: refreshMsOf(request.resolution),
    retry: false,
  })
  usePrefetchedRanges(symbol, request, query.isSuccess)
  const minutes = useLiveMinutes(symbol)
  const isFeedDelayed = useIsFeedDelayed(symbol)
  const chart = query.data
  // 조회 응답에 든 분까지는 REST 값을 믿고, 그 뒤에 받은 진행 분들만 얹음
  const bars =
    chart === undefined
      ? []
      : mergeLiveMinutes(
          visibleBars(chart, request),
          minutes,
          request.resolution,
          query.dataUpdatedAt,
        )
  return {
    chart,
    bars,
    isError: query.isError,
    isDelayed: isFeedDelayed || chart?.isDelayed === true,
  }
}

/**
 * 지금 탭의 봉을 받은 뒤 나머지 간단 모드 탭을 하나씩 미리 받아 둠.
 * 한꺼번에 보내지 않는 것은 데몬이 처음 보는 종목이면 증권사를 부르기 때문임(호출 한도).
 */
function usePrefetchedRanges(symbol: StreamSymbol, shown: RangeRequest, isShownLoaded: boolean) {
  const client = useQueryClient()
  const isSimpleRange = PREFETCHED_RANGES.includes(shown)
  useEffect(() => {
    if (!isShownLoaded || !isSimpleRange) return undefined
    let isCancelled = false
    void (async () => {
      for (const range of PREFETCHED_RANGES) {
        if (isCancelled) return
        if (range !== shown) await client.prefetchQuery(chartQueryOptions(symbol, range))
      }
    })()
    return () => {
      isCancelled = true
    }
    // 종목이 바뀌면 다시 받고, 탭만 바꾼 것으로는 다시 돌지 않게 종목 값으로만 묶음
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [client, symbol.market, symbol.code, isShownLoaded, isSimpleRange])
}
