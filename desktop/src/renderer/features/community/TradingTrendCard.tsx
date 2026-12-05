import { useQuery } from '@tanstack/react-query'
import type { ApiTradingTrend } from '@renderer/generated/api-trading-trend'
import { marketApi } from '@renderer/data/api/market'
import { localClient } from '@renderer/data/client/LocalClient'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import { formatDecimal, formatPercentFromRatio, signOf } from '@renderer/shared/format/decimal'

/** 데몬은 종목별로 10분에 한 번만 수급을 새로 받으므로 화면은 5분마다 다시 읽음. */
export const TREND_REFRESH_MS = 5 * 60_000

type NetBuy = ApiTradingTrend['netBuys'][number]

const INVESTOR_LABELS: Record<NetBuy['investor'], string> = {
  INDIVIDUAL: '개인',
  FOREIGNER: '외국인',
  INSTITUTION: '기관',
}

/**
 * 국내 종목의 수급 요약(F12). 순매수 합과 증감률은 데몬이 계산한 값을 그대로 보임.
 * 정보 표시일 뿐 자동 주문의 입력이 아님.
 */
export function TradingTrendCard({ symbol }: { readonly symbol: StreamSymbol }) {
  const trend = useQuery({
    queryKey: ['trading-trend', symbol.market, symbol.code] as const,
    queryFn: () => marketApi(localClient).tradingTrend(symbol),
    refetchInterval: TREND_REFRESH_MS,
    retry: false,
  })
  return (
    <section aria-label="수급 요약">
      <h4 className="drawer-heading">
        수급 요약
        {trend.data?.isDelayed === true && <span className="chip warn-chip">지연</span>}
      </h4>
      {trend.isPending && <p className="placeholder small">수급을 불러오고 있습니다</p>}
      {trend.isError && (
        <p className="warn small">수급을 불러오지 못했습니다. 잠시 뒤 다시 열어 주세요</p>
      )}
      {trend.data !== undefined && <TrendBody trend={trend.data} />}
    </section>
  )
}

function TrendBody({ trend }: { readonly trend: ApiTradingTrend }) {
  if (trend.latestDate === null)
    return <p className="placeholder small">이 종목은 수급 자료가 없습니다</p>
  return (
    <>
      <table className="order-table financial-table" aria-label="투자자별 순매수">
        <thead>
          <tr>
            <th scope="col">순매수(주)</th>
            <th scope="col" className="num">
              {dayLabel(trend.latestDate)}
              {trend.isLatestProvisional && <span className="chip">잠정</span>}
            </th>
            <th scope="col" className="num">
              5일
            </th>
            <th scope="col" className="num">
              20일
            </th>
          </tr>
        </thead>
        <tbody>
          {trend.netBuys.map((row) => (
            <tr key={row.investor}>
              <th scope="row">{INVESTOR_LABELS[row.investor]}</th>
              <Volume value={row.latest} />
              <Volume value={row.shortWindow} />
              <Volume value={row.longWindow} />
            </tr>
          ))}
        </tbody>
      </table>
      <dl className="account-brief-grid trend-facts" aria-label="수급 지표">
        <Fact label="외국인 보유" date={trend.foreignHolding?.date}>
          {trend.foreignHolding === null ? '—' : formatPercentFromRatio(trend.foreignHolding.value)}
        </Fact>
        <Fact label="공매도 비중" date={trend.shortSelling?.date}>
          {trend.shortSelling === null ? '—' : formatPercentFromRatio(trend.shortSelling.value)}
        </Fact>
        <Fact label="신용 잔고" date={trend.marginLoan?.date}>
          {trend.marginLoan === null ? '—' : <MarginLoan loan={trend.marginLoan} />}
        </Fact>
        <Fact label="프로그램 순매수" date={trend.program?.date}>
          {trend.program === null ? '—' : <Signed value={trend.program.value} suffix="주" />}
        </Fact>
      </dl>
      <p className="placeholder small">
        합은 확정된 거래일만 더한 값입니다. 신용 잔고는 다음 영업일 새벽에 반영됩니다
      </p>
    </>
  )
}

function Volume({ value }: { readonly value: string | null }) {
  if (value === null) return <td className="num">—</td>
  return (
    <td className={`num ${signOf(value)}`}>
      <SignedText value={value} />
    </td>
  )
}

function Fact({
  label,
  date,
  children,
}: {
  readonly label: string
  readonly date: string | undefined
  readonly children: React.ReactNode
}) {
  return (
    <div>
      <dt>
        {label}
        {date !== undefined && <span className="small"> {dayLabel(date)}</span>}
      </dt>
      <dd className="num">{children}</dd>
    </div>
  )
}

function MarginLoan({ loan }: { readonly loan: NonNullable<ApiTradingTrend['marginLoan']> }) {
  return (
    <>
      {formatDecimal(loan.balance)}주
      {loan.balanceRate !== null && ` (${formatPercentFromRatio(loan.balanceRate)})`}
      {loan.changeOverShortWindow !== null && (
        <span className={`small ${signOf(loan.changeOverShortWindow)}`}>
          {' '}
          5일 전보다 {signOf(loan.changeOverShortWindow) === 'up' ? '+' : ''}
          {formatPercentFromRatio(loan.changeOverShortWindow)}
        </span>
      )}
    </>
  )
}

function Signed({ value, suffix }: { readonly value: string; readonly suffix: string }) {
  return (
    <span className={signOf(value)}>
      <SignedText value={value} />
      {suffix}
    </span>
  )
}

/** 양수에 +를 붙여 순매수·순매도를 색 없이도 가릴 수 있게 함. */
function SignedText({ value }: { readonly value: string }) {
  const formatted = formatDecimal(value)
  return <>{signOf(value) === 'up' ? `+${formatted}` : formatted}</>
}

/** `2026-12-04` → `12/04`. */
function dayLabel(date: string): string {
  return `${date.slice(5, 7)}/${date.slice(8, 10)}`
}
