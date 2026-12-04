import { useQuery } from '@tanstack/react-query'
import type {
  ApiDividendPayment,
  ApiDividendYieldPoint,
  ApiDividends,
} from '@renderer/generated/api-dividends'
import { knowledgeApi } from '@renderer/data/api/knowledge'
import { ApiError } from '@renderer/data/client/Client'
import { localClient } from '@renderer/data/client/LocalClient'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import { formatDecimal, formatPercentFromRatio } from '@renderer/shared/format/decimal'
import { openExternal } from '@renderer/shared/openExternal'

const KIND_LABELS: Record<ApiDividendPayment['kind'], string> = {
  YEAR_END: '결산',
  QUARTERLY: '분기',
  INTERIM: '중간',
  MONTHLY: '월',
  SEMIANNUAL: '반기',
  ANNUAL: '연',
  SPECIAL: '특별',
  OTHER: '기타',
}

const FREQUENCY_LABELS: Record<number, string> = { 1: '연 1회', 2: '반기', 4: '분기', 12: '월' }

const percent = (ratio: string | null) => (ratio === null ? '—' : formatPercentFromRatio(ratio))
/** 1주당 배당금. 원화는 1,444원, 달러는 US$ 0.2625처럼 받은 자릿수 그대로 적음. */
function perShare(payment: ApiDividendPayment): string {
  const amount = formatDecimal(payment.perShare.amount)
  return payment.perShare.currency === 'USD' ? 'US' + DOLLAR_SIGN + ' ' + amount : amount + '원'
}

const DOLLAR_SIGN = '\u0024'

/**
 * 종목 정보 서랍의 배당 탭: 주기·직전 배당·평균 수익률, 수익률 추이, 다음 배당, 배당 내역.
 * 날짜는 모두 배당기준일 기준이며 수익률은 데몬이 계산한 값을 적기만 함.
 * 국내는 DART의 배당 결정 공시, 미국은 Massive의 배당 내역이 원천임.
 */
export function DividendsTab({ symbol }: { readonly symbol: StreamSymbol }) {
  const dividends = useQuery({
    queryKey: ['fundamentals', 'dividends', symbol.market, symbol.code] as const,
    queryFn: () => knowledgeApi(localClient).dividends(symbol),
    retry: false,
    staleTime: 60 * 60_000,
  })
  if (dividends.isPending)
    return (
      <p className="placeholder small">
        배당 내역을 읽고 있습니다. 처음 여는 종목은 십여 초가 걸릴 수 있습니다
      </p>
    )
  if (dividends.isError) return <LoadFailure error={dividends.error} />
  if (dividends.data.payments.length === 0)
    return (
      <p className="placeholder small">
        {symbol.market === 'KR'
          ? '최근 여섯 해에 배당 결정 공시가 없습니다'
          : '배당 내역이 없는 종목입니다'}
      </p>
    )
  return <History dividends={dividends.data} />
}

function LoadFailure({ error }: { readonly error: unknown }) {
  const isMissing = error instanceof ApiError && error.status === 404
  return (
    <p className={isMissing ? 'placeholder small' : 'warn small'}>
      {isMissing
        ? '배당 내역을 찾을 수 없는 종목입니다'
        : '배당 내역을 불러오지 못했습니다. 잠시 뒤 다시 열어 주세요'}
    </p>
  )
}

function History({ dividends }: { readonly dividends: ApiDividends }) {
  const { latest, upcoming } = dividends
  return (
    <>
      <dl className="summary-cells financial-cells" aria-label="배당 요약">
        <div className="summary-cell">
          <dt>배당 주기</dt>
          <dd>{frequencyOf(dividends.paymentsPerYear)}</dd>
          <dd className="small">{monthsOf(dividends.recordMonths)}</dd>
        </div>
        <div className="summary-cell">
          <dt>직전 1주당 배당금</dt>
          <dd className="num">{latest === null ? '—' : perShare(latest)}</dd>
          <dd className="small num">
            {latest === null ? '—' : `${latest.recordDate} · ${KIND_LABELS[latest.kind]}`}
          </dd>
        </div>
        <div className="summary-cell">
          <dt>평균 연 배당수익률</dt>
          <dd className="num">{percent(dividends.averageAnnualYield)}</dd>
          <dd className="small">최근 5년</dd>
        </div>
      </dl>
      <YieldTrend points={dividends.yieldTrend} />
      {upcoming !== null && <Upcoming payment={upcoming} />}
      <table className="order-table financial-table" aria-label="배당 내역">
        <thead>
          <tr>
            <th>배당기준일</th>
            <th>지급일</th>
            <th className="num">1주당 배당금</th>
            <th className="num">배당수익률</th>
          </tr>
        </thead>
        <tbody>
          {dividends.payments.map((payment) => (
            <tr key={`${payment.recordDate}-${payment.kind}`}>
              <th scope="row">
                <RecordDate payment={payment} />{' '}
                <span className="small">{KIND_LABELS[payment.kind]}</span>
              </th>
              <td>{payment.payableOn ?? '미정'}</td>
              <td className="num">{perShare(payment)}</td>
              <td className="num">{percent(payment.trailingYield)}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className="small financial-note">
        {dividends.symbol.market === 'KR'
          ? '배당 결정 공시 기준이며 날짜는 배당기준일입니다. 배당수익률은 그날까지 최근 12개월 배당 합을 그날 종가로 나눈 값입니다. 결산배당의 지급일은 주주총회 뒤에 정해져 공시에 없습니다.'
          : '출처는 Massive이며 날짜는 배당기준일입니다. 금액은 뒤에 있은 주식 분할을 반영한 값이고, 배당수익률은 그날까지 최근 12개월 배당 합을 그날 종가(수정주가)로 나눈 값입니다.'}
      </p>
    </>
  )
}

/** 국내 배당은 기준일을 누르면 결정 공시 원문을 열고, 원문이 없는 미국 배당은 날짜만 적음. */
function RecordDate({ payment }: { readonly payment: ApiDividendPayment }) {
  const url = payment.url
  if (url === null) return <span className="num">{payment.recordDate}</span>
  return (
    <button type="button" className="link" onClick={() => openExternal(url)}>
      {payment.recordDate}
    </button>
  )
}

function frequencyOf(paymentsPerYear: number | null): string {
  if (paymentsPerYear === null) return '최근 2년 배당 없음'
  return FREQUENCY_LABELS[paymentsPerYear] ?? `연 ${paymentsPerYear}회`
}

function monthsOf(months: readonly number[]): string {
  return months.length === 0 ? '—' : `기준일 ${months.join('·')}월`
}

function Upcoming({ payment }: { readonly payment: ApiDividendPayment }) {
  return (
    <dl className="dividend-upcoming" aria-label="다음 배당">
      <dt>다음 배당</dt>
      <dd>
        기준일 <span className="num">{payment.recordDate}</span> · 지급{' '}
        <span className="num">{payment.payableOn ?? '미정'}</span> · 1주당{' '}
        <span className="num">{perShare(payment)}</span>
      </dd>
      <dd className="small">
        {payment.exDate === null
          ? '배당기준일에 주주여야 받습니다. 결제에 2영업일이 걸리므로 기준일 2영업일 전까지 사야 합니다.'
          : '배당락일은 ' + payment.exDate + '입니다. 그 전날까지 사야 이번 배당을 받습니다.'}
      </dd>
    </dl>
  )
}

const TREND_WIDTH = 300
const TREND_HEIGHT = 56

/** 최근 1년 배당수익률의 선 그래프. 좌표를 잡으려고만 비율을 숫자로 바꾸며 값 계산은 하지 않음. */
function YieldTrend({ points }: { readonly points: readonly ApiDividendYieldPoint[] }) {
  const last = points.at(-1)
  if (last === undefined || points.length < 2) return null
  const ratios = points.map((point) => Number(point.trailingYield))
  const top = Math.max(...ratios)
  const bottom = Math.min(...ratios)
  const span = top - bottom
  const path = ratios
    .map((ratio, index) => {
      const x = (index / (ratios.length - 1)) * TREND_WIDTH
      const y = span === 0 ? TREND_HEIGHT / 2 : (1 - (ratio - bottom) / span) * TREND_HEIGHT
      return `${index === 0 ? 'M' : 'L'}${x.toFixed(1)},${y.toFixed(1)}`
    })
    .join(' ')
  return (
    <figure className="dividend-trend">
      <figcaption className="small">
        배당수익률 최근 1년 · 현재 <span className="num">{percent(last.trailingYield)}</span>
      </figcaption>
      <svg
        viewBox={`0 -2 ${TREND_WIDTH} ${TREND_HEIGHT + 4}`}
        preserveAspectRatio="none"
        role="img"
        aria-label="배당수익률 최근 1년 추이"
      >
        <path d={path} />
      </svg>
    </figure>
  )
}
