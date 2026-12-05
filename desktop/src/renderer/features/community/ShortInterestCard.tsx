import { useQuery } from '@tanstack/react-query'
import type { ApiShortInterest } from '@renderer/generated/api-short-interest'
import { marketApi } from '@renderer/data/api/market'
import { localClient } from '@renderer/data/client/LocalClient'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import { formatDecimal, formatPercentFromRatio, signOf } from '@renderer/shared/format/decimal'

/** 공매도 잔고는 한 달에 두 번 나오고 데몬도 하루에 한 번만 받으므로 화면은 한 시간마다 다시 읽음. */
export const SHORT_INTEREST_REFRESH_MS = 60 * 60_000

/**
 * 미국 종목의 수급 심리(F12): 공매도 잔고와 유동 주식 대비 비율. 비율과 증감률은 데몬이 계산한 값을 그대로 보임.
 * 정보 표시일 뿐 자동 주문의 입력이 아님.
 */
export function ShortInterestCard({ symbol }: { readonly symbol: StreamSymbol }) {
  const shortInterest = useQuery({
    queryKey: ['short-interest', symbol.market, symbol.code] as const,
    queryFn: () => marketApi(localClient).shortInterest(symbol),
    refetchInterval: SHORT_INTEREST_REFRESH_MS,
    retry: false,
  })
  return (
    <section aria-label="수급 심리">
      <h4 className="drawer-heading">
        수급 심리
        {shortInterest.data?.isDelayed === true && <span className="chip warn-chip">지연</span>}
      </h4>
      {shortInterest.isPending && (
        <p className="placeholder small">
          공매도 잔고를 불러오고 있습니다. 30초쯤 걸릴 수 있습니다
        </p>
      )}
      {shortInterest.isError && (
        <p className="warn small">공매도 잔고를 불러오지 못했습니다. 1분 뒤 다시 열어 주세요</p>
      )}
      {shortInterest.data !== undefined && <ShortInterestBody summary={shortInterest.data} />}
    </section>
  )
}

function ShortInterestBody({ summary }: { readonly summary: ApiShortInterest }) {
  const latest = summary.latest
  if (latest === null)
    return <p className="placeholder small">이 종목은 공매도 잔고 자료가 없습니다</p>
  return (
    <>
      <dl className="account-brief-grid trend-facts" aria-label="공매도 잔고">
        <div>
          <dt>
            공매도 잔고 <span className="small">{dayLabel(latest.settlementDate)}</span>
          </dt>
          <dd className="num">
            {formatDecimal(latest.shares)}주
            {summary.changeFromPrevious !== null && (
              <span className={`small ${signOf(summary.changeFromPrevious)}`}>
                {' '}
                직전보다 {signOf(summary.changeFromPrevious) === 'up' ? '+' : ''}
                {formatPercentFromRatio(summary.changeFromPrevious)}
              </span>
            )}
          </dd>
        </div>
        <div>
          <dt>유동 주식 대비</dt>
          <dd className="num">
            {summary.floatRatio === null ? '—' : formatPercentFromRatio(summary.floatRatio)}
          </dd>
        </div>
        <div>
          <dt>상환 소요일</dt>
          <dd className="num">{latest.daysToCover === null ? '—' : `${latest.daysToCover}일`}</dd>
        </div>
        <div>
          <dt>하루 평균 거래량</dt>
          <dd className="num">
            {latest.averageDailyVolume === null
              ? '—'
              : `${formatDecimal(latest.averageDailyVolume)}주`}
          </dd>
        </div>
      </dl>
      <p className="placeholder small">
        FINRA가 한 달에 두 번 집계하는 값입니다. 상환 소요일은 평균 거래량으로 잔고를 모두 되사는 데
        걸리는 날 수입니다
      </p>
    </>
  )
}

/** `2026-11-13` → `11/13`. */
function dayLabel(date: string): string {
  return `${date.slice(5, 7)}/${date.slice(8, 10)}`
}
