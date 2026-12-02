import { useQuery } from '@tanstack/react-query'
import type { ApiDaySummary, PriceChange } from '@renderer/generated/api-day-summary'
import type { StreamOrderBookLevel } from '@renderer/generated/stream-server-message'
import { marketApi } from '@renderer/data/api/market'
import { tradingApi } from '@renderer/data/api/trading'
import { localClient } from '@renderer/data/client/LocalClient'
import { useDrawersStore, useIsDrawerOpen } from '@renderer/data/store/drawers'
import { useStockStore } from '@renderer/data/store/stock'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import { useLiveOrderBook, useLiveQuote } from '@renderer/data/stream/useLivePrices'
import { TICKET_REFRESH_MS } from '@renderer/features/order/ActiveOrderModal'
import { ORDER_QUERY_KEYS } from '@renderer/features/order/OrderTabs'
import {
  formatDecimal,
  formatMoney,
  formatPercentFromRatio,
  signOf,
} from '@renderer/shared/format/decimal'
import { StockFlagChips } from '@renderer/shared/ui/StockFlagChips'

/** 호가는 매도 5단·매수 5단을 표시함. */
export const VISIBLE_LEVELS = 5

/**
 * 하루 요약과 종목 경고를 다시 읽는 간격.
 * 데몬은 이때 읽은 요약으로 실시간 현재가에 등락을 붙이므로, 종목을 보는 동안 계속 읽어야 새 거래일로 넘어감.
 */
export const DAY_SUMMARY_REFRESH_MS = 60_000

/**
 * 2번 가격 영역: 현재가와 전일 대비 등락, 하루 요약, 종목 경고, 호가 5단.
 * 현재가·호가는 스트림(종목별 최신값, 250ms 묶음)에서 오고 끊기면 "지연" 칩.
 * 금액 계산은 하지 않고 데몬이 준 등락을 그대로 보임.
 */
export function PriceArea() {
  const symbol = useStockStore((s) => s.current)
  if (symbol === null) return <p className="placeholder">종목을 고르면 현재가와 호가가 보입니다</p>
  return <PriceOf symbol={symbol} />
}

function PriceOf({ symbol }: { readonly symbol: StreamSymbol }) {
  // 스트림이 끊기면 PollingFallbackAgent가 채운 REST 값이 보이고 "지연" 칩이 붙음(D21)
  const { quote, isDelayed } = useLiveQuote(symbol)
  const book = useLiveOrderBook(symbol)
  const isInfoOpen = useIsDrawerOpen('stockInfo')
  const toggleDrawer = useDrawersStore((s) => s.toggle)
  const summary = useQuery({
    queryKey: ['market', 'day-summary', symbol.market, symbol.code] as const,
    queryFn: () => marketApi(localClient).daySummary(symbol),
    refetchInterval: DAY_SUMMARY_REFRESH_MS,
    retry: false,
  })
  const flags = useQuery({
    queryKey: ['stocks', 'flags', symbol.market, symbol.code] as const,
    queryFn: () => marketApi(localClient).stockFlags(symbol),
    refetchInterval: DAY_SUMMARY_REFRESH_MS,
    retry: false,
  })
  // 체결에 실려 온 등락이 있으면 그것을, 아직 없으면(휴장·첫 체결 전) 가장 최근 거래일의 등락을 보임
  const change = quote?.change ?? summary.data?.change ?? null
  return (
    <div className="price-area">
      <header className="price-head">
        <span className="price-label">현재가</span>
        {isDelayed && <span className="chip warn-chip">지연</span>}
        {flags.isError ? <StockFlagChips flags={null} /> : null}
        {flags.data !== undefined && <StockFlagChips flags={flags.data} />}
        <span className="spacer" />
        <button
          type="button"
          aria-pressed={isInfoOpen}
          className={isInfoOpen ? 'active' : undefined}
          onClick={() => toggleDrawer('stockInfo')}
        >
          ⓘ 정보
        </button>
      </header>
      <div className="price-main">
        <span className="price-last num" aria-label="현재가">
          {quote === undefined ? '—' : formatMoney(quote.last.amount, quote.last.currency)}
        </span>
        {change !== null && <ChangeLabel change={change} />}
      </div>
      <DaySummary symbol={symbol} summary={summary.data} isError={summary.isError} />
      <OrderBook asks={book?.asks ?? []} bids={book?.bids ?? []} />
    </div>
  )
}

function ChangeLabel({ change }: { readonly change: PriceChange }) {
  const sign = signOf(change.amount.amount)
  const arrow = sign === 'up' ? '▲' : sign === 'down' ? '▼' : '—'
  const amount = formatDecimal(change.amount.amount.replace(/^-/, ''))
  return (
    <span className={`price-change num ${sign}`} aria-label="전일 대비">
      {arrow} {amount}
      {change.rate !== null &&
        ` (${sign === 'up' ? '+' : ''}${formatPercentFromRatio(change.rate)})`}
    </span>
  )
}

function DaySummary({
  symbol,
  summary,
  isError,
}: {
  readonly symbol: StreamSymbol
  readonly summary: ApiDaySummary | undefined
  readonly isError: boolean
}) {
  // 상·하한가는 3번 영역이 받는 주문 가능 정보에 들어 있어 같은 조회 결과를 함께 씀
  const ticket = useQuery({
    queryKey: ORDER_QUERY_KEYS.ticket(symbol),
    queryFn: () => tradingApi(localClient).ticket(symbol),
    refetchInterval: TICKET_REFRESH_MS,
    retry: false,
  })
  if (isError) return <p className="warn small">시가·고가·저가를 불러오지 못했습니다</p>
  const limits = ticket.data?.priceLimits ?? null
  const money = (value: { amount: string } | null | undefined) =>
    value === null || value === undefined ? '—' : formatDecimal(value.amount)
  return (
    <dl className="day-summary" aria-label="하루 요약">
      <Item label="시가" value={money(summary?.open)} />
      <Item label="고가" value={money(summary?.high)} tone="up" />
      <Item label="저가" value={money(summary?.low)} tone="down" />
      <Item label="전일" value={money(summary?.previousClose)} />
      <Item label="상한" value={money(limits?.upper)} />
      <Item label="하한" value={money(limits?.lower)} />
      <Item label="거래량" value={summary === undefined ? '—' : formatDecimal(summary.volume)} />
      {summary !== undefined && (
        <dd className="day-summary-note small">
          {summary.tradingDay.slice(5)} 거래일 기준{summary.isDelayed ? ' · 지연' : ''}
        </dd>
      )}
    </dl>
  )
}

function Item({
  label,
  value,
  tone,
}: {
  readonly label: string
  readonly value: string
  readonly tone?: 'up' | 'down'
}) {
  return (
    <div className="day-summary-item">
      <dt>{label}</dt>
      <dd className={`num${tone === undefined ? '' : ` ${tone}`}`}>{value}</dd>
    </div>
  )
}

function OrderBook({
  asks,
  bids,
}: {
  readonly asks: readonly StreamOrderBookLevel[]
  readonly bids: readonly StreamOrderBookLevel[]
}) {
  const shownAsks = asks.slice(0, VISIBLE_LEVELS).reverse()
  const shownBids = bids.slice(0, VISIBLE_LEVELS)
  // 잔량 막대의 길이는 보이는 호가 중 가장 큰 잔량 대비 비율임(수량 비교일 뿐 금액 계산이 아님)
  const largest = Math.max(1, ...[...shownAsks, ...shownBids].map((l) => Number(l.quantity)))
  return (
    <table className="order-book" aria-label="호가">
      <tbody>
        {shownAsks.map((level, index) => (
          <LevelRow key={`ask-${index}`} level={level} side="ask" largest={largest} />
        ))}
        {shownBids.map((level, index) => (
          <LevelRow key={`bid-${index}`} level={level} side="bid" largest={largest} />
        ))}
        {shownAsks.length === 0 && shownBids.length === 0 && (
          <tr>
            <td className="placeholder" colSpan={2}>
              호가를 기다리고 있습니다
            </td>
          </tr>
        )}
      </tbody>
    </table>
  )
}

function LevelRow({
  level,
  side,
  largest,
}: {
  readonly level: StreamOrderBookLevel
  readonly side: 'ask' | 'bid'
  readonly largest: number
}) {
  const share = Math.min(100, (Number(level.quantity) / largest) * 100)
  return (
    <tr className={`level ${side}`}>
      <td className="num">{formatDecimal(level.price.amount)}</td>
      <td className="num qty">
        <span className="qty-bar" style={{ width: `${share}%` }} aria-hidden />
        <span className="qty-text">{formatDecimal(level.quantity)}</span>
      </td>
    </tr>
  )
}
