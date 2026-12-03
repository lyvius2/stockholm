import type { ApiDisclosures } from '@renderer/generated/api-disclosures'
import type { ApiDividends } from '@renderer/generated/api-dividends'
import type { ApiFinancials } from '@renderer/generated/api-financials'
import type { ApiIndustry } from '@renderer/generated/api-industry'
import type { ApiSymbolNews } from '@renderer/generated/api-symbol-news'
import type { Client } from '../client/Client'
import type { StreamSymbol } from '../stream/MarketStream'
import { query } from './market'

/** 데몬이 수집해 둔 공용 자료(공시 등) API. 사용자 데이터가 아니므로 세션만 있으면 누구나 같은 값을 받음. */
export function knowledgeApi(client: Client) {
  return {
    news: (symbol: StreamSymbol, limit?: number) =>
      client.request<ApiSymbolNews>(
        'GET',
        `/news?${query({ market: symbol.market, code: symbol.code, limit })}`,
      ),
    financials: (symbol: StreamSymbol) =>
      client.request<ApiFinancials>(
        'GET',
        `/fundamentals/financials?${query({ market: symbol.market, code: symbol.code })}`,
      ),
    dividends: (symbol: StreamSymbol) =>
      client.request<ApiDividends>(
        'GET',
        `/fundamentals/dividends?${query({ market: symbol.market, code: symbol.code })}`,
      ),
    industry: (symbol: StreamSymbol) =>
      client.request<ApiIndustry>(
        'GET',
        `/fundamentals/industry?${query({ market: symbol.market, code: symbol.code })}`,
      ),
    disclosures: (symbol: StreamSymbol, limit?: number) =>
      client.request<ApiDisclosures>(
        'GET',
        `/disclosures?${query({ market: symbol.market, code: symbol.code, limit })}`,
      ),
  }
}
