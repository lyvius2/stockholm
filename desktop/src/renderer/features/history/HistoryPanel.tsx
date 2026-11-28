import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import type { ApiOrderListing } from '@renderer/generated/api-order-listing'
import type { DisplayCurrency, HistoryTab, PeriodUnit } from '@renderer/generated/api-panel-view'
import type {
  ApiRealizedGroup,
  ApiRealizedSummary,
  ApiRealizedTrade,
} from '@renderer/generated/api-realized-history'
import type { ApiTradeGroup } from '@renderer/generated/api-trade-history'
import { historyApi, type HistoryRequest } from '@renderer/data/api/history'
import { localClient } from '@renderer/data/client/LocalClient'
import { useOrderUiStore } from '@renderer/data/store/orderUi'
import { usePanelViewStore } from '@renderer/data/store/panelView'
import { useStockStore } from '@renderer/data/store/stock'
import { useStockName } from '@renderer/data/stock/useStockName'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import { PanelFrame } from '@renderer/layout/PanelFrame'
import {
  formatDecimal,
  formatMoney,
  formatPercentFromRatio,
  signOf,
} from '@renderer/shared/format/decimal'
import { maskIf } from '@renderer/shared/format/hidden'
import {
  PERIOD_UNIT_LABEL,
  QUICK_RANGE_LABEL,
  isValidRange,
  quickRange,
  type DateRange,
  type QuickRange,
} from './historyRange'

export const HISTORY_QUERY_PREFIX = ['history'] as const
/** 체결내역 탭의 미체결 상태 폴링 간격(3번 영역 미체결 탭과 같음). */
export const ORDERS_REFRESH_MS = 5_000

type MarketFilter = 'ALL' | 'KR' | 'US'
type SideFilter = 'ALL' | 'BUY' | 'SELL'
type OrderFilter = 'ALL' | 'FILLED' | 'OPEN'

const TAB_LABEL: Record<HistoryTab, string> = {
  REALIZED: '손익',
  ORDERS: '체결내역',
  TRADES: '매매내역',
}
const MARKET_LABEL: Record<MarketFilter, string> = { ALL: '전체', KR: '국내', US: '미국' }
const SIDE_LABEL: Record<SideFilter, string> = { ALL: '매매', BUY: '매수', SELL: '매도' }
const ORIGIN_LABEL: Record<string, string> = {
  MANUAL: '수동',
  AI_RECOMMENDED: 'AI 추천',
  AUTO_BUY: '자동',
  AUTO_SELL: '자동',
}
const STATUS_LABEL: Record<ApiOrderListing['status'], string> = {
  PENDING: '체결 대기',
  PARTIALLY_FILLED: '부분 체결',
  PENDING_CANCEL: '처리 중',
  PENDING_AMEND: '처리 중',
  FILLED: '체결',
  CANCELLED: '취소',
  REJECTED: '거부',
  CANCEL_REJECTED: '취소 거부',
  AMEND_REJECTED: '정정 거부',
  REPLACED: '정정됨',
  UNKNOWN: '확인 중',
}
const FLAG: Record<StreamSymbol['market'], string> = { KR: '🇰🇷', US: '🇺🇸' }

/**
 * 거래내역 패널(F20): 손익(F2) · 체결내역(F14) · 매매내역.
 * 숫자는 데몬이 계산한 문자열을 표기만 함. 탭·기간 단위·표시 통화·금액 숨김은 사용자 설정(F18과 공유).
 * 날짜 범위와 열림 상태는 저장하지 않음.
 */
export function HistoryPanel({ now = new Date() }: { readonly now?: Date }) {
  const view = usePanelViewStore((s) => s.view)
  const change = usePanelViewStore((s) => s.change)
  const queryClient = useQueryClient()
  const [range, setRange] = useState<DateRange>(() => quickRange('QUARTER', now))
  const [quick, setQuick] = useState<QuickRange | null>('QUARTER')
  const [market, setMarket] = useState<MarketFilter>('ALL')
  const [side, setSide] = useState<SideFilter>('ALL')
  const [codeFilter, setCodeFilter] = useState('')
  const isRangeValid = isValidRange(range)
  // 날짜 그대로 보냄. 시장별 시간대 해석(국내 KST·미국 ET)은 데몬이 함
  const request: HistoryRequest | null = isRangeValid
    ? {
        from: range.fromDate,
        to: range.toDate,
        unit: view.periodUnit,
        ...(market === 'ALL' ? {} : { market }),
      }
    : null
  const hide = view.hideAmounts
  const showsUs = market !== 'KR'

  function pickQuick(kind: QuickRange) {
    setQuick(kind)
    setRange(quickRange(kind, now))
  }

  return (
    <PanelFrame
      kind="history"
      title="거래내역"
      controls={
        <>
          <div className="chips" role="tablist" aria-label="거래내역 탭">
            {(Object.keys(TAB_LABEL) as HistoryTab[]).map((tab) => (
              <button
                key={tab}
                type="button"
                role="tab"
                className="chip"
                aria-selected={view.historyTab === tab}
                onClick={() => void change({ historyTab: tab })}
              >
                {TAB_LABEL[tab]}
              </button>
            ))}
          </div>
          <div className="chips" role="group" aria-label="시장">
            {(Object.keys(MARKET_LABEL) as MarketFilter[]).map((m) => (
              <button
                key={m}
                type="button"
                className="chip"
                aria-pressed={market === m}
                onClick={() => setMarket(m)}
              >
                {MARKET_LABEL[m]}
              </button>
            ))}
          </div>
          {showsUs && (
            <div className="chips" role="group" aria-label="미국 종목 표시 통화">
              {(['LOCAL', 'KRW'] as DisplayCurrency[]).map((currency) => (
                <button
                  key={currency}
                  type="button"
                  className="chip"
                  aria-pressed={view.displayCurrency === currency}
                  onClick={() => void change({ displayCurrency: currency })}
                >
                  {currency === 'LOCAL' ? '외화' : '원화'}
                </button>
              ))}
            </div>
          )}
          <button
            type="button"
            className="link"
            title="다시 불러오기"
            aria-label="다시 불러오기"
            onClick={() => void queryClient.invalidateQueries({ queryKey: HISTORY_QUERY_PREFIX })}
          >
            ↻
          </button>
        </>
      }
      footer={
        <>
          <span>
            토스 종료 주문 조회 캐시에 선입선출로 계산한 내역입니다 · 본인 계좌만 보입니다
          </span>
          {showsUs && (
            <span className="warn">🇺🇸 미국 종목의 날짜는 미국 동부시간(ET) 기준입니다</span>
          )}
        </>
      }
    >
      <div className="period-row">
        <div className="chips" role="group" aria-label="기간 단위">
          {(Object.keys(PERIOD_UNIT_LABEL) as PeriodUnit[]).map((unit) => (
            <button
              key={unit}
              type="button"
              className="chip"
              aria-pressed={view.periodUnit === unit}
              onClick={() => void change({ periodUnit: unit })}
            >
              {PERIOD_UNIT_LABEL[unit]}
            </button>
          ))}
        </div>
        <span className="range-inputs">
          <input
            type="date"
            aria-label="시작일"
            value={range.fromDate}
            onChange={(e) => {
              setQuick(null)
              setRange({ ...range, fromDate: e.target.value })
            }}
          />
          <span>~</span>
          <input
            type="date"
            aria-label="종료일"
            value={range.toDate}
            onChange={(e) => {
              setQuick(null)
              setRange({ ...range, toDate: e.target.value })
            }}
          />
        </span>
        <div className="chips" role="group" aria-label="빠른 선택">
          {(Object.keys(QUICK_RANGE_LABEL) as QuickRange[]).map((kind) => (
            <button
              key={kind}
              type="button"
              className="chip"
              aria-pressed={quick === kind}
              onClick={() => pickQuick(kind)}
            >
              {QUICK_RANGE_LABEL[kind]}
            </button>
          ))}
        </div>
        {view.historyTab !== 'REALIZED' && (
          <div className="chips" role="group" aria-label="매매구분">
            {(Object.keys(SIDE_LABEL) as SideFilter[]).map((s) => (
              <button
                key={s}
                type="button"
                className="chip"
                aria-pressed={side === s}
                onClick={() => setSide(s)}
              >
                {SIDE_LABEL[s]}
              </button>
            ))}
          </div>
        )}
        <input
          className="code-filter"
          aria-label="종목 코드"
          placeholder="종목 코드…"
          value={codeFilter}
          onChange={(e) => setCodeFilter(e.target.value.trim().toUpperCase())}
        />
      </div>
      {!isRangeValid && (
        <p className="warn small" role="alert">
          시작일이 종료일보다 늦습니다
        </p>
      )}
      {request !== null && view.historyTab === 'REALIZED' && (
        <RealizedTab
          request={request}
          hide={hide}
          currency={view.displayCurrency}
          codeFilter={codeFilter}
          year={Number(range.toDate.slice(0, 4))}
        />
      )}
      {request !== null && view.historyTab === 'ORDERS' && (
        <OrdersTab request={request} hide={hide} side={side} codeFilter={codeFilter} />
      )}
      {request !== null && view.historyTab === 'TRADES' && (
        <TradesTab
          request={request}
          hide={hide}
          currency={view.displayCurrency}
          side={side}
          codeFilter={codeFilter}
        />
      )}
    </PanelFrame>
  )
}

/** 미국 종목 금액: 외화 그대로 또는 원화 환산(환율이 없으면 외화에 "환율 없음"을 덧붙임). */
function amountText(
  local: { amount: string; currency: string },
  krw: { amount: string; currency: string } | null,
  currency: DisplayCurrency,
  hide: boolean,
): string {
  if (local.currency === 'KRW' || currency === 'LOCAL')
    return maskIf(hide, formatMoney(local.amount, local.currency))
  if (krw === null) return `${maskIf(hide, formatMoney(local.amount, local.currency))} (환율 없음)`
  return maskIf(hide, formatMoney(krw.amount, krw.currency))
}

function totalsText(
  totals: Record<string, { amount: string; currency: string }>,
  hide: boolean,
): string {
  const entries = Object.values(totals)
  if (entries.length === 0) return '—'
  return entries.map((m) => maskIf(hide, formatMoney(m.amount, m.currency))).join(' · ')
}

function signedPercent(ratio: string): string {
  const text = formatPercentFromRatio(ratio)
  return signOf(ratio) === 'up' ? `+${text}` : text
}

function SymbolCell({ symbol }: { readonly symbol: StreamSymbol }) {
  const name = useStockName(symbol)
  const select = useStockStore((s) => s.select)
  return (
    <button
      type="button"
      className="watch-pick"
      aria-label={`${name} 보기`}
      onClick={() => select(symbol)}
    >
      <span className="watch-name">
        {FLAG[symbol.market]} {name}
      </span>
      <span className="watch-code small">{symbol.code}</span>
    </button>
  )
}

function RealizedTab({
  request,
  hide,
  currency,
  codeFilter,
  year,
}: {
  readonly request: HistoryRequest
  readonly hide: boolean
  readonly currency: DisplayCurrency
  readonly codeFilter: string
  readonly year: number
}) {
  const [showsTax, setShowsTax] = useState(false)
  const realized = useQuery({
    queryKey: [...HISTORY_QUERY_PREFIX, 'realized', request] as const,
    queryFn: () => historyApi(localClient).realized(request),
    retry: false,
  })
  const gains = useQuery({
    queryKey: [...HISTORY_QUERY_PREFIX, 'capital-gains', year] as const,
    queryFn: () => historyApi(localClient).capitalGains(year),
    enabled: showsTax,
    retry: false,
  })
  if (realized.isError) return <p className="warn">손익을 불러오지 못했습니다</p>
  if (realized.data === undefined) return <p className="placeholder">불러오는 중…</p>
  const summary = realized.data.summary
  return (
    <>
      <SummaryCard summary={summary} hide={hide} />
      <button
        type="button"
        className="link small"
        aria-expanded={showsTax}
        onClick={() => setShowsTax((v) => !v)}
      >
        양도세 손익 {showsTax ? '감추기' : '보기'}
      </button>
      {showsTax && (
        <p className="tax-card small" aria-label="양도세 안내">
          {gains.data === undefined
            ? '불러오는 중…'
            : gains.data.gainKrw === null
              ? `${gains.data.year}년 해외주식 양도세 · 환율을 알 수 없는 거래가 있어 계산하지 못했습니다`
              : `${gains.data.year}년 해외주식 양도세 (안내용) · 양도차익 합계 ${maskIf(hide, formatMoney(gains.data.gainKrw.amount, 'KRW'))} − 기본공제 ${formatMoney(gains.data.basicDeductionKrw.amount, 'KRW')} → 대상 금액 ${maskIf(hide, formatMoney(gains.data.taxableKrw?.amount ?? '0', 'KRW'))} · 예상 부과액 ${maskIf(hide, formatMoney(gains.data.estimatedTaxKrw?.amount ?? '0', 'KRW'))} (22% = 양도소득세 20% + 지방소득세 2%) · 환율은 체결 시각의 환율로 어림한 값입니다 · 실제 신고는 증권사 자료를 기준으로 하세요`}
        </p>
      )}
      {realized.data.groups.length === 0 && (
        <p className="placeholder small">기간 안에 실현된 손익이 없습니다</p>
      )}
      {realized.data.groups.map((group) => (
        <RealizedGroupView
          key={group.key.label}
          group={group}
          hide={hide}
          currency={currency}
          codeFilter={codeFilter}
        />
      ))}
    </>
  )
}

function SummaryCard({
  summary,
  hide,
}: {
  readonly summary: ApiRealizedSummary
  readonly hide: boolean
}) {
  const realizedKrw = summary.realizedKrw
  const sign = realizedKrw === null ? 'flat' : signOf(realizedKrw.amount)
  return (
    <div className="summary-card" aria-label="손익 요약">
      <div className="summary-main">
        <span className="small">실현손익 · {summary.count}건</span>
        <span className={`big num ${sign}`}>
          {realizedKrw === null
            ? totalsText(summary.realized, hide)
            : maskIf(hide, formatMoney(realizedKrw.amount, 'KRW'))}
        </span>
        {summary.returnRate !== null && (
          <span className={`num ${sign}`}>({signedPercent(summary.returnRate)})</span>
        )}
      </div>
      <dl className="kv2 small">
        <dt>매매손익</dt>
        <dd className="num">
          {summary.tradePnlKrw === null
            ? '—'
            : maskIf(hide, formatMoney(summary.tradePnlKrw.amount, 'KRW'))}
        </dd>
        <dt>환차손익</dt>
        <dd className="num">
          {summary.fxPnlKrw === null
            ? '—'
            : maskIf(hide, formatMoney(summary.fxPnlKrw.amount, 'KRW'))}
        </dd>
        <dt>매수금액</dt>
        <dd className="num">{totalsText(summary.buyAmount, hide)}</dd>
        <dt>매도금액</dt>
        <dd className="num">{totalsText(summary.sellAmount, hide)}</dd>
        <dt>수수료·세금</dt>
        <dd className="num">{totalsText(summary.costs, hide)}</dd>
      </dl>
    </div>
  )
}

function RealizedGroupView({
  group,
  hide,
  currency,
  codeFilter,
}: {
  readonly group: ApiRealizedGroup
  readonly hide: boolean
  readonly currency: DisplayCurrency
  readonly codeFilter: string
}) {
  const trades = group.trades.filter((t) => codeFilter === '' || t.symbol.code.includes(codeFilter))
  if (trades.length === 0) return null
  const hasUs = trades.some((t) => t.symbol.market === 'US')
  const krw = group.summary.realizedKrw
  return (
    <section className="history-group" aria-label={`${group.key.label} 묶음`}>
      <header className="group-head small">
        <span>
          {group.key.label} · {group.summary.count}건{hasUs && ' (KST · 🇺🇸 ET)'}
        </span>
        <span className={`num ${krw === null ? '' : signOf(krw.amount)}`}>
          {krw === null
            ? totalsText(group.summary.realized, hide)
            : maskIf(hide, formatMoney(krw.amount, 'KRW'))}
          {group.summary.returnRate !== null && ` (${signedPercent(group.summary.returnRate)})`}
        </span>
      </header>
      <ul className="history-rows">
        {trades.map((trade) => (
          <RealizedRow key={trade.disposalId} trade={trade} hide={hide} currency={currency} />
        ))}
      </ul>
    </section>
  )
}

function RealizedRow({
  trade,
  hide,
  currency,
}: {
  readonly trade: ApiRealizedTrade
  readonly hide: boolean
  readonly currency: DisplayCurrency
}) {
  const sign = signOf(trade.realized.amount)
  return (
    <li className="history-row" data-order-id={trade.brokerOrderId}>
      <SymbolCell symbol={trade.symbol} />
      <span className="num">매도 {maskIf(hide, formatDecimal(trade.quantity))}주</span>
      <span className={`num ${sign}`}>
        {amountText(trade.realized, trade.realizedKrw, currency, hide)}
      </span>
      <span className={`num ${sign}`}>
        {trade.returnRate === null ? '—' : signedPercent(trade.returnRate)}
      </span>
      <span className="small">보유 {trade.holdingDays}일</span>
      <span className="chip">{ORIGIN_LABEL[trade.lotOrigin] ?? trade.lotOrigin}</span>
    </li>
  )
}

function OrdersTab({
  request,
  hide,
  side,
  codeFilter,
}: {
  readonly request: HistoryRequest
  readonly hide: boolean
  readonly side: SideFilter
  readonly codeFilter: string
}) {
  const [filter, setFilter] = useState<OrderFilter>('ALL')
  const orders = useQuery({
    queryKey: [...HISTORY_QUERY_PREFIX, 'orders', request] as const,
    queryFn: () => historyApi(localClient).orders(request),
    // 미체결이 섞여 있어 정정·취소 뒤의 상태 확정을 받으려고 3번 영역과 같은 간격으로 폴링함
    refetchInterval: ORDERS_REFRESH_MS,
    retry: false,
  })
  if (orders.isError) return <p className="warn">체결내역을 불러오지 못했습니다</p>
  if (orders.data === undefined) return <p className="placeholder">불러오는 중…</p>
  const isOpen = (o: ApiOrderListing) =>
    o.canCancel || o.status === 'PENDING_CANCEL' || o.status === 'PENDING_AMEND'
  const rows = orders.data.filter(
    (o) =>
      (side === 'ALL' || o.side === side) &&
      (codeFilter === '' || o.symbol.code.includes(codeFilter)) &&
      (filter === 'ALL' || (filter === 'OPEN' ? isOpen(o) : o.filledQuantity !== '0')),
  )
  const openCount = orders.data.filter(isOpen).length
  return (
    <>
      <div className="chips small" role="group" aria-label="체결 여부">
        {(['ALL', 'FILLED', 'OPEN'] as OrderFilter[]).map((f) => (
          <button
            key={f}
            type="button"
            className="chip"
            aria-pressed={filter === f}
            onClick={() => setFilter(f)}
          >
            {f === 'ALL' ? '전체' : f === 'FILLED' ? '체결' : `미체결 ${openCount}`}
          </button>
        ))}
      </div>
      <div className="table-scroll">
        <table className="order-table" aria-label="체결내역">
          <thead>
            <tr>
              <th>종목 / 매매구분</th>
              <th>주문수량 / 단가</th>
              <th>체결수량 / 단가</th>
              <th>미체결 / 수수료</th>
              <th>주문 / 종료 시각</th>
              <th>상태</th>
              <th>출처</th>
              <th></th>
            </tr>
          </thead>
          <tbody>
            {rows.map((o) => (
              <OrderRow key={o.brokerOrderId} order={o} hide={hide} />
            ))}
            {rows.length === 0 && (
              <tr>
                <td colSpan={8} className="placeholder">
                  주문이 없습니다
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
    </>
  )
}

function OrderRow({ order, hide }: { readonly order: ApiOrderListing; readonly hide: boolean }) {
  const name = useStockName(order.symbol)
  const open = useOrderUiStore((s) => s.open)
  const sideLabel = order.side === 'BUY' ? '매수' : '매도'
  const kindLabel = order.replacesBrokerOrderId !== null ? `${sideLabel}정정` : sideLabel
  return (
    <tr data-order-id={order.brokerOrderId}>
      <td>
        <b>{name}</b> <span className="small">{order.symbol.code}</span>
        <br />
        <span className={order.side === 'BUY' ? 'up' : 'down'}>{kindLabel}</span>
        {order.replacesBrokerOrderId !== null && (
          <span className="small"> ▸ 원주문 …{order.replacesBrokerOrderId.slice(-4)}</span>
        )}
      </td>
      <td className="num">
        {order.quantity === null ? '—' : maskIf(hide, formatDecimal(order.quantity))}
        <br />
        {order.limitPrice
          ? maskIf(hide, formatDecimal(order.limitPrice.amount))
          : order.orderAmount
            ? `금액 ${maskIf(hide, formatDecimal(order.orderAmount.amount))}`
            : '시장가'}
      </td>
      <td className="num">
        {maskIf(hide, formatDecimal(order.filledQuantity))}
        <br />
        {order.averageFilledPrice
          ? maskIf(hide, formatDecimal(order.averageFilledPrice.amount))
          : '—'}
      </td>
      <td className="num">
        {maskIf(hide, formatDecimal(order.remaining))}
        <br />
        {order.fee ? maskIf(hide, formatDecimal(order.fee.amount)) : '—'}
      </td>
      <td className="small">
        {timeLabel(order.orderedAt)}
        <br />
        {order.closedAt === null ? '—' : timeLabel(order.closedAt)}
      </td>
      <td>
        <span className="chip">{STATUS_LABEL[order.status]}</span>
      </td>
      <td>
        <span className="chip">{ORIGIN_LABEL[order.origin] ?? order.origin}</span>
      </td>
      <td className="row-actions">
        {order.canAmend && (
          <button type="button" onClick={() => open({ kind: 'amend', order })}>
            정정
          </button>
        )}
        {order.canCancel && (
          <button type="button" onClick={() => open({ kind: 'cancel', order })}>
            취소
          </button>
        )}
      </td>
    </tr>
  )
}

function TradesTab({
  request,
  hide,
  currency,
  side,
  codeFilter,
}: {
  readonly request: HistoryRequest
  readonly hide: boolean
  readonly currency: DisplayCurrency
  readonly side: SideFilter
  readonly codeFilter: string
}) {
  const trades = useQuery({
    queryKey: [...HISTORY_QUERY_PREFIX, 'trades', request] as const,
    queryFn: () => historyApi(localClient).trades(request),
    retry: false,
  })
  if (trades.isError) return <p className="warn">매매내역을 불러오지 못했습니다</p>
  if (trades.data === undefined) return <p className="placeholder">불러오는 중…</p>
  if (trades.data.groups.length === 0)
    return <p className="placeholder small">기간 안에 체결이 없습니다</p>
  return (
    <>
      {trades.data.groups.map((group) => (
        <TradeGroupView
          key={group.key.label}
          group={group}
          hide={hide}
          currency={currency}
          side={side}
          codeFilter={codeFilter}
        />
      ))}
    </>
  )
}

function TradeGroupView({
  group,
  hide,
  currency,
  side,
  codeFilter,
}: {
  readonly group: ApiTradeGroup
  readonly hide: boolean
  readonly currency: DisplayCurrency
  readonly side: SideFilter
  readonly codeFilter: string
}) {
  const orders = group.orders.filter(
    (o) =>
      (side === 'ALL' || o.side === side) &&
      (codeFilter === '' || o.symbol.code.includes(codeFilter)),
  )
  if (orders.length === 0) return null
  const hasUs = orders.some((o) => o.symbol.market === 'US')
  return (
    <section className="history-group" aria-label={`${group.key.label} 매매`}>
      <header className="group-head small">
        <span>
          {group.key.label}
          {hasUs && <span className="warn"> 🇺🇸 미국 동부시간(ET)</span>} · {group.count}건
        </span>
        <span className="num">
          매수 {totalsText(group.buyAmount, hide)} · 매도 {totalsText(group.sellAmount, hide)}
        </span>
      </header>
      <ul className="history-rows">
        {orders.map((o) => (
          <TradeRow key={o.brokerOrderId} order={o} hide={hide} currency={currency} />
        ))}
      </ul>
    </section>
  )
}

function TradeRow({
  order,
  hide,
  currency,
}: {
  readonly order: ApiOrderListing
  readonly hide: boolean
  readonly currency: DisplayCurrency
}) {
  void currency
  return (
    <li className="history-row" data-order-id={order.brokerOrderId}>
      <SymbolCell symbol={order.symbol} />
      <span className={order.side === 'BUY' ? 'up' : 'down'}>
        {order.side === 'BUY' ? '매수' : '매도'} {maskIf(hide, formatDecimal(order.filledQuantity))}
        주
      </span>
      <span className="num">
        {order.filledAmount
          ? maskIf(hide, formatMoney(order.filledAmount.amount, order.filledAmount.currency))
          : '—'}
      </span>
      <span className="num">
        {order.averageFilledPrice
          ? maskIf(hide, formatDecimal(order.averageFilledPrice.amount))
          : '—'}
      </span>
      <span className="small">
        수수료 {order.fee ? maskIf(hide, formatDecimal(order.fee.amount)) : '—'}
      </span>
      <span className="small">{order.closedAt === null ? '—' : timeLabel(order.closedAt)}</span>
    </li>
  )
}

function timeLabel(iso: string): string {
  return new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).format(new Date(iso))
}
