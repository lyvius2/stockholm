import type { ApiChart, Resolution } from '@renderer/generated/api-chart'
import type { ApiDaySummary } from '@renderer/generated/api-day-summary'
import type { ApiMarketSessions } from '@renderer/generated/api-market-sessions'
import type { ApiIndexTicker } from '@renderer/generated/api-index-ticker'
import type { ApiMoverBoard, Market } from '@renderer/generated/api-mover-board'
import type { ApiOrderBook } from '@renderer/generated/api-order-book'
import type { ApiQuote } from '@renderer/generated/api-quote'
import type { ApiShortInterest } from '@renderer/generated/api-short-interest'
import type { ApiStockFlags } from '@renderer/generated/api-stock-flags'
import type { ApiStockSummary } from '@renderer/generated/api-stock-summary'
import type { ApiTradingTrend } from '@renderer/generated/api-trading-trend'
import type { Client } from '../client/Client'
import type { StreamSymbol } from '../stream/MarketStream'

export interface ChartRequest {
  readonly symbol: StreamSymbol
  readonly resolution: Resolution
  readonly before?: string
  readonly count?: number
}

/** 공용 시세·종목 마스터 API. 사용자 데이터가 아니므로 세션만 있으면 누구나 같은 값을 받음. */
export function marketApi(client: Client) {
  return {
    chart: ({ symbol, resolution, before, count }: ChartRequest) =>
      client.request<ApiChart>(
        'GET',
        `/market/chart?${query({ market: symbol.market, code: symbol.code, resolution, before, count })}`,
      ),
    movers: (market: Market) =>
      client.request<ApiMoverBoard>('GET', `/market/movers?${query({ market })}`),
    indexTicker: () => client.request<ApiIndexTicker>('GET', '/market/index-ticker'),
    sessions: () => client.request<ApiMarketSessions>('GET', '/market/sessions'),
    quote: (symbol: StreamSymbol) =>
      client.request<ApiQuote>(
        'GET',
        `/market/quote?${query({ market: symbol.market, code: symbol.code })}`,
      ),
    orderBook: (symbol: StreamSymbol) =>
      client.request<ApiOrderBook>(
        'GET',
        `/market/order-book?${query({ market: symbol.market, code: symbol.code })}`,
      ),
    daySummary: (symbol: StreamSymbol) =>
      client.request<ApiDaySummary>(
        'GET',
        `/market/day-summary?${query({ market: symbol.market, code: symbol.code })}`,
      ),
    stockFlags: (symbol: StreamSymbol) =>
      client.request<ApiStockFlags>(
        'GET',
        `/stocks/${encodeURIComponent(symbol.market)}/${encodeURIComponent(symbol.code)}/flags`,
      ),
    searchStocks: (text: string, limit?: number) =>
      client.request<ApiStockSummary[]>('GET', `/stocks?${query({ query: text, limit })}`),
    findStock: (symbol: StreamSymbol) =>
      client.request<ApiStockSummary>(
        'GET',
        `/stocks/${encodeURIComponent(symbol.market)}/${encodeURIComponent(symbol.code)}`,
      ),
    /** 미국 종목의 공매도 잔고 요약. 미국 종목이 아니면 데몬이 400을 줌. */
    shortInterest: (symbol: StreamSymbol) =>
      client.request<ApiShortInterest>(
        'GET',
        `/short-interest?${query({ market: symbol.market, code: symbol.code })}`,
      ),
    /** 국내 종목의 수급 요약. 국내 종목이 아니면 데몬이 400을 줌. */
    tradingTrend: (symbol: StreamSymbol) =>
      client.request<ApiTradingTrend>(
        'GET',
        `/trading-trend?${query({ market: symbol.market, code: symbol.code })}`,
      ),
  }
}

/** undefined인 항목은 빼고 쿼리 문자열을 만듦. */
export function query(params: Record<string, string | number | undefined>): string {
  const search = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined) search.set(key, String(value))
  }
  return search.toString()
}
