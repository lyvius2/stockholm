import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import type {
  ApiMarketValuation,
  ApiPortfolioValuation,
} from '@renderer/generated/api-portfolio-valuation'
import type { PortfolioMarket } from '@renderer/generated/api-panel-view'
import { portfolioApi } from '@renderer/data/api/portfolio'
import { ApiError } from '@renderer/data/client/Client'
import { localClient } from '@renderer/data/client/LocalClient'
import { useIsRestricted } from '@renderer/data/store/session'
import { RestrictedNotice } from '@renderer/features/restricted/RestrictedNotice'
import { usePanelViewStore } from '@renderer/data/store/panelView'
import { PanelFrame } from '@renderer/layout/PanelFrame'
import { formatMoney, formatPercentFromRatio, signOf } from '@renderer/shared/format/decimal'
import { maskIf } from '@renderer/shared/format/hidden'

/** 예수금·매수 가능은 60초 폴링(증권사 ACCOUNT 그룹 초당 1회 한도 안). 시세 반영은 데몬이 다시 계산해 줌. */
export const VALUATION_REFRESH_MS = 60_000
export const VALUATION_QUERY_KEY = ['portfolio', 'valuation'] as const

const MARKET_LABEL: Record<PortfolioMarket, string> = { ALL: '전체', KR: '국내', US: '미국' }

/**
 * 보유주식 평가금액 패널(F18).
 * 숫자는 모두 데몬이 계산한 문자열이며 여기서는 표기만 함(금액 숨김은 ••••로 가리고 수익률은 그대로 표시함).
 * 종목을 바꿔도 패널은 유지됨(계좌 단위 정보).
 */
export function PortfolioPanel() {
  const view = usePanelViewStore((s) => s.view)
  const change = usePanelViewStore((s) => s.change)
  const [isTodayOpen, setTodayOpen] = useState(false)
  // 조회 제한 모드(토스 키 없음)에서는 계좌를 조회하지 않고 같은 안내만 표시함
  const restricted = useIsRestricted()
  const valuation = useQuery({
    queryKey: VALUATION_QUERY_KEY,
    queryFn: () => portfolioApi(localClient).valuation(),
    refetchInterval: VALUATION_REFRESH_MS,
    retry: false,
    enabled: !restricted,
  })
  const hide = view.hideAmounts
  const data = valuation.data

  return (
    <PanelFrame
      kind="portfolio"
      title={
        <>
          평가금액{' '}
          <span
            className="hint"
            title="보유 주식의 현재가 × 수량을 합한 값입니다. 미국 주식은 실시간 환율로 원화 환산합니다"
          >
            ?
          </span>
        </>
      }
      controls={
        <>
          <div className="chips" role="tablist" aria-label="시장">
            {(Object.keys(MARKET_LABEL) as PortfolioMarket[]).map((market) => (
              <button
                key={market}
                type="button"
                role="tab"
                className="chip"
                aria-selected={view.portfolioMarket === market}
                onClick={() => void change({ portfolioMarket: market })}
              >
                {MARKET_LABEL[market]}
              </button>
            ))}
          </div>
          <label className="small panel-setting">
            <input
              type="checkbox"
              checked={hide}
              onChange={(e) => void change({ hideAmounts: e.target.checked })}
            />
            금액 숨김
          </label>
        </>
      }
      footer="토스 계좌·보유·매수 가능 금액 API와 시세로 계산합니다 · 미국 주식은 환율로 원화 환산 · 본인 계좌만 보이고 계좌번호는 표시하지 않습니다"
    >
      {restricted ? (
        <RestrictedNotice />
      ) : valuation.isError ? (
        <p className="warn">{errorText(valuation.error)}</p>
      ) : data === undefined ? (
        <p className="placeholder">평가금액을 불러오는 중…</p>
      ) : (
        <ValuationBody
          valuation={data}
          market={view.portfolioMarket}
          hide={hide}
          isTodayOpen={isTodayOpen}
          onToggleToday={() => setTodayOpen((v) => !v)}
        />
      )}
    </PanelFrame>
  )
}

function errorText(error: unknown): string {
  if (error instanceof ApiError && (error.status === 403 || error.status === 428))
    return '본인 토스 키를 등록해야 합니다'
  return '평가금액을 불러오지 못했습니다'
}

function ValuationBody({
  valuation,
  market,
  hide,
  isTodayOpen,
  onToggleToday,
}: {
  readonly valuation: ApiPortfolioValuation
  readonly market: PortfolioMarket
  readonly hide: boolean
  readonly isTodayOpen: boolean
  readonly onToggleToday: () => void
}) {
  const byMarket = valuation.byMarket.find((m) => m.market === market)
  const total = market === 'ALL' ? totalOf(valuation) : marketOf(byMarket)
  const krwCash = valuation.cashBuyingPower['KRW']
  const usdCash = valuation.cashBuyingPower['USD']
  const risers = valuation.byMarket
    .filter((m) => market === 'ALL' || m.market === market)
    .reduce((n, m) => n + m.risers, 0)
  const fallers = valuation.byMarket
    .filter((m) => market === 'ALL' || m.market === market)
    .reduce((n, m) => n + m.fallers, 0)

  return (
    <>
      {valuation.isDelayed && <span className="chip warn-chip">지연</span>}
      <div className="big num" aria-label="평가금액">
        {total.marketValue === null
          ? '환산 불가'
          : maskIf(hide, formatMoney(total.marketValue.amount, total.marketValue.currency))}
      </div>
      <div
        className={`num pl ${total.profitLoss === null ? '' : signOf(total.profitLoss.amount)}`}
        aria-label="평가손익"
      >
        {total.profitLoss === null
          ? '—'
          : `${arrowOf(total.profitLoss.amount)} ${maskIf(hide, formatMoney(total.profitLoss.amount, total.profitLoss.currency))}`}
        {total.returnRate !== null && ` (${signedPercent(total.returnRate)})`}
      </div>
      <dl className="kv2">
        <dt>매수금액</dt>
        <dd className="num">
          {total.purchaseAmount === null
            ? '—'
            : maskIf(hide, formatMoney(total.purchaseAmount.amount, total.purchaseAmount.currency))}
        </dd>
        <dt>일간 손익</dt>
        <dd className={`num ${total.todayChange === null ? '' : signOf(total.todayChange.amount)}`}>
          {total.todayChange === null
            ? '—'
            : maskIf(hide, formatMoney(total.todayChange.amount, total.todayChange.currency))}
        </dd>
        <dt>매수 가능(현금·원화)</dt>
        <dd className="num">
          {krwCash === undefined
            ? '—'
            : maskIf(hide, formatMoney(krwCash.amount, krwCash.currency))}
        </dd>
        <dt>외화 예수금</dt>
        <dd className="num">
          {usdCash === undefined
            ? '—'
            : maskIf(hide, formatMoney(usdCash.amount, usdCash.currency))}
        </dd>
        {valuation.fxUsdKrw !== null && (
          <>
            <dt>환율(USD/KRW)</dt>
            <dd className="num">{valuation.fxUsdKrw.rate}</dd>
          </>
        )}
      </dl>
      <button type="button" className="link" aria-expanded={isTodayOpen} onClick={onToggleToday}>
        오늘 내 주식은 {isTodayOpen ? '▴' : '▾'}
      </button>
      {isTodayOpen && (
        <p className="today-summary small" aria-label="오늘 요약">
          오늘 평가손익{' '}
          <b
            className={`num ${total.todayChange === null ? '' : signOf(total.todayChange.amount)}`}
          >
            {total.todayChange === null
              ? '—'
              : maskIf(hide, formatMoney(total.todayChange.amount, total.todayChange.currency))}
          </b>{' '}
          · 오른 종목 {risers} · 내린 종목 {fallers} · 실현손익·체결 건수·자동 매수 노출은 준비
          중입니다
        </p>
      )}
    </>
  )
}

interface Shown {
  readonly marketValue: { amount: string; currency: string } | null
  readonly profitLoss: { amount: string; currency: string } | null
  readonly purchaseAmount: { amount: string; currency: string } | null
  readonly returnRate: string | null
  readonly todayChange: { amount: string; currency: string } | null
}

function totalOf(valuation: ApiPortfolioValuation): Shown {
  const kr = valuation.byMarket.find((m) => m.market === 'KR')
  const hasUsHoldings = valuation.byMarket.some((m) => m.market === 'US' && m.holdings.length > 0)
  return {
    marketValue: valuation.totalMarketValueKrw,
    profitLoss: valuation.totalProfitLossKrw,
    // 전체 매수금액·오늘 변동의 원화 합은 데몬이 아직 주지 않음. 미국 보유가 있으면 국내 값을 전체처럼 보이지 않게 비움
    purchaseAmount: hasUsHoldings ? null : (kr?.purchaseAmount ?? null),
    returnRate: valuation.totalReturnRate,
    todayChange: hasUsHoldings ? null : (kr?.todayChange ?? null),
  }
}

function marketOf(byMarket: ApiMarketValuation | undefined): Shown {
  if (byMarket === undefined)
    return {
      marketValue: null,
      profitLoss: null,
      purchaseAmount: null,
      returnRate: null,
      todayChange: null,
    }
  return {
    marketValue: byMarket.marketValue,
    profitLoss: byMarket.profitLoss,
    purchaseAmount: byMarket.purchaseAmount,
    returnRate: byMarket.returnRate,
    todayChange: byMarket.todayChange,
  }
}

function arrowOf(amount: string): string {
  const sign = signOf(amount)
  return sign === 'up' ? '▲' : sign === 'down' ? '▼' : ''
}

export function signedPercent(ratio: string): string {
  const text = formatPercentFromRatio(ratio)
  return signOf(ratio) === 'up' ? `+${text}` : text
}
