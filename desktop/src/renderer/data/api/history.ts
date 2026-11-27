import type { ApiCapitalGains } from '@renderer/generated/api-capital-gains'
import type { ApiOrderListing } from '@renderer/generated/api-order-listing'
import type { PeriodUnit } from '@renderer/generated/api-panel-view'
import type { ApiRealizedHistory } from '@renderer/generated/api-realized-history'
import type { ApiTradeHistory } from '@renderer/generated/api-trade-history'
import type { Client } from '../client/Client'
import { query } from './market'

export interface HistoryRequest {
  /** 날짜(YYYY-MM-DD, 끝 날짜 포함). 데몬이 국내는 한국 시간, 미국은 미국 동부시간으로 해석함. */
  readonly from: string
  readonly to: string
  readonly unit?: PeriodUnit
  readonly market?: 'KR' | 'US'
}

/** 거래내역(F20). 세션 사용자의 로컬 캐시만 읽으며 계좌번호는 오지 않음. */
export function historyApi(client: Client) {
  const params = (request: HistoryRequest) =>
    query({ from: request.from, to: request.to, unit: request.unit, market: request.market })
  return {
    realized: (request: HistoryRequest) =>
      client.request<ApiRealizedHistory>('GET', `/history/realized?${params(request)}`),
    orders: (request: HistoryRequest) =>
      client.request<ApiOrderListing[]>('GET', `/history/orders?${params(request)}`),
    trades: (request: HistoryRequest) =>
      client.request<ApiTradeHistory>('GET', `/history/trades?${params(request)}`),
    capitalGains: (year: number) =>
      client.request<ApiCapitalGains>('GET', `/history/capital-gains?${query({ year })}`),
  }
}
