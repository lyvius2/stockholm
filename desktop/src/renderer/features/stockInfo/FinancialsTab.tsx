import { useQuery } from '@tanstack/react-query'
import type { ApiFinancialYear, ApiFinancials } from '@renderer/generated/api-financials'
import { knowledgeApi } from '@renderer/data/api/knowledge'
import { ApiError } from '@renderer/data/client/Client'
import { localClient } from '@renderer/data/client/LocalClient'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import {
  formatDecimal,
  formatLargeAmount,
  largeUnitOf,
  formatPercentFromRatio,
  signOf,
} from '@renderer/shared/format/decimal'
import { openExternal } from '@renderer/shared/openExternal'

type Money = ApiFinancialYear['revenue']

const amount = (value: Money) => (value === null ? '—' : formatLargeAmount(value))
const percent = (ratio: string | null) => (ratio === null ? '—' : formatPercentFromRatio(ratio))

/** 표의 행. 금액은 통화에 맞는 단위(억원·백만 달러)로, 비율은 데몬이 계산한 값을 백분율로 적기만 함. */
const ROWS: ReadonlyArray<{
  readonly label: string
  readonly value: (year: ApiFinancialYear) => string
}> = [
  { label: '매출액', value: (y) => amount(y.revenue) },
  { label: '매출총이익', value: (y) => amount(y.grossProfit) },
  { label: '영업이익', value: (y) => amount(y.operatingIncome) },
  { label: '영업이익률', value: (y) => percent(y.operatingMargin) },
  { label: '당기순이익', value: (y) => amount(y.netIncome) },
  {
    label: 'EPS',
    value: (y) => (y.earningsPerShare === null ? '—' : formatDecimal(y.earningsPerShare.amount)),
  },
  { label: '부채비율', value: (y) => percent(y.debtRatio) },
  { label: 'ROE', value: (y) => percent(y.returnOnEquity) },
]

/**
 * 종목 정보 서랍의 재무제표 탭: 가장 최근 연간 보고서의 3개년 주요 항목.
 * 데몬이 국내는 DART, 미국은 SEC에서 받아 하루 동안 기억한 값을 읽음.
 */
export function FinancialsTab({ symbol }: { readonly symbol: StreamSymbol }) {
  const financials = useQuery({
    queryKey: ['fundamentals', 'financials', symbol.market, symbol.code] as const,
    queryFn: () => knowledgeApi(localClient).financials(symbol),
    retry: false,
    staleTime: 60 * 60_000,
  })
  if (financials.isPending) return <p className="placeholder small">재무제표를 읽고 있습니다</p>
  if (financials.isError) return <LoadFailure error={financials.error} />
  return <Statements financials={financials.data} />
}

function LoadFailure({ error }: { readonly error: unknown }) {
  const isMissing = error instanceof ApiError && error.status === 404
  return (
    <p className={isMissing ? 'placeholder small' : 'warn small'}>
      {isMissing
        ? '아직 연간 보고서가 없거나 재무제표를 내지 않는 종목입니다'
        : '재무제표를 불러오지 못했습니다. 잠시 뒤 다시 열어 주세요'}
    </p>
  )
}

function Statements({ financials }: { readonly financials: ApiFinancials }) {
  const latest = financials.years[0]
  if (latest === undefined)
    return <p className="placeholder small">연간 보고서에 재무 항목이 없습니다</p>
  const growthSign = latest.revenueGrowth === null ? 'flat' : signOf(latest.revenueGrowth)
  const isDomestic = financials.symbol.market === 'KR'
  const unit = largeUnitOf(isDomestic ? 'KRW' : 'USD')
  return (
    <>
      <dl className="summary-cells financial-cells" aria-label="재무 요약">
        <div className="summary-cell">
          <dt>매출액 · {latest.year}</dt>
          <dd className="num">{amount(latest.revenue)}</dd>
          <dd className={`small num ${growthSign}`}>
            전년 대비{' '}
            {latest.revenueGrowth === null
              ? '—'
              : `${growthSign === 'up' ? '+' : ''}${formatPercentFromRatio(latest.revenueGrowth)}`}
          </dd>
        </div>
        <div className="summary-cell">
          <dt>영업이익</dt>
          <dd className="num">{amount(latest.operatingIncome)}</dd>
          <dd className="small num">이익률 {percent(latest.operatingMargin)}</dd>
        </div>
        <div className="summary-cell">
          <dt>ROE</dt>
          <dd className="num">{percent(latest.returnOnEquity)}</dd>
          <dd className="small num">부채비율 {percent(latest.debtRatio)}</dd>
        </div>
      </dl>
      <table className="order-table financial-table" aria-label="재무제표">
        <thead>
          <tr>
            <th>
              {financials.basis === 'CONSOLIDATED' ? '연결' : '별도'} · {unit}
            </th>
            {financials.years.map((year) => (
              <th key={year.year} className="num">
                {year.year}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {ROWS.map((row) => (
            <tr key={row.label}>
              <th scope="row">{row.label}</th>
              {financials.years.map((year) => (
                <td key={year.year} className="num">
                  {row.value(year)}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
      <p className="small financial-note">
        {isDomestic
          ? '사업보고서 기준이며 EPS는 원, ROE는 기말 자본으로 나눈 값입니다.'
          : '연간 보고서(10-K) 기준이며 연도는 회계연도가 끝난 해입니다. EPS는 달러(희석), ROE는 기말 자본으로 나눈 값입니다.'}{' '}
        <button type="button" className="link" onClick={() => openExternal(financials.url)}>
          {isDomestic ? '사업보고서 원문 ↗' : '연간 보고서 원문 ↗'}
        </button>
      </p>
    </>
  )
}
