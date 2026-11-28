import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import type {
  ApiConditionLegRecord,
  ApiConditionalOrder,
} from '@renderer/generated/api-conditional-orders'
import { tradingApi } from '@renderer/data/api/trading'
import { ApiError } from '@renderer/data/client/Client'
import { localClient } from '@renderer/data/client/LocalClient'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import { formatDecimal, formatMoney } from '@renderer/shared/format/decimal'
import { CONDITIONAL_STATUS_LABEL, LEG_STATUS_LABEL } from './conditionalLabels'

/** 조건주문 목록은 토스가 원본이라 저장하지 않고 모달이 열린 동안 15초마다 다시 읽음(조회 한도 초당 10). */
export const CONDITIONAL_LIST_REFRESH_MS = 15_000

export const conditionalOrdersQueryKey = (symbol: StreamSymbol) =>
  ['conditional-orders', 'OPEN', symbol.market, symbol.code] as const

interface ConditionalOrderListProps {
  readonly symbol: StreamSymbol
  /** 보내는 중·결과 모름 요청이 있으면 수정 대상을 바꿀 수 없음. */
  readonly isAmendLocked: boolean
  readonly onAmend: (order: ApiConditionalOrder) => void
}

/**
 * 이 종목의 열린 조건주문(토스 앱에서 등록한 것도 표시됨)과 수정·취소.
 * 취소는 가드레일 없이 확인 한 번. 결과를 모르면 데몬이 "확인 중"으로 돌려주고 목록으로 확정됨.
 */
export function ConditionalOrderList({
  symbol,
  isAmendLocked,
  onAmend,
}: ConditionalOrderListProps) {
  const queryClient = useQueryClient()
  const orders = useQuery({
    queryKey: conditionalOrdersQueryKey(symbol),
    queryFn: () => tradingApi(localClient).conditionalOrders('OPEN', symbol),
    refetchInterval: CONDITIONAL_LIST_REFRESH_MS,
    retry: false,
  })
  const [cancelTarget, setCancelTarget] = useState<ApiConditionalOrder | null>(null)
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState<string | null>(null)

  async function confirmCancel() {
    if (cancelTarget === null) return
    setBusy(true)
    setMessage(null)
    try {
      const result = await tradingApi(localClient).cancelConditional(
        cancelTarget.conditionalOrderId,
      )
      setMessage(
        result.state === 'CANCELED'
          ? '취소됐습니다'
          : '취소 확인 중 — 목록이 갱신되면 결과가 확정됩니다',
      )
      setCancelTarget(null)
      void queryClient.invalidateQueries({ queryKey: conditionalOrdersQueryKey(symbol) })
    } catch (e) {
      setMessage(
        e instanceof ApiError
          ? `취소하지 못했습니다: ${e.message}`
          : '응답이 오지 않았습니다. 목록을 새로 고쳐 결과를 확인하세요',
      )
    } finally {
      setBusy(false)
    }
  }

  const list = orders.data?.conditionalOrders ?? []
  return (
    <section className="conditional-list" aria-label="열린 조건주문">
      <h3>
        열린 조건주문 {list.length}
        {orders.isError && <span className="chip warn-chip">조회 실패</span>}
      </h3>
      {orders.data !== undefined && list.length === 0 && (
        <p className="placeholder">이 종목에 열린 조건주문이 없습니다</p>
      )}
      {list.map((order) => (
        <article key={order.conditionalOrderId} className="conditional-row">
          <div className="conditional-head">
            <b>{order.type}</b>
            <span className="chip">{CONDITIONAL_STATUS_LABEL[order.status]}</span>
            <span className="num">{formatDecimal(order.quantity)}주</span>
            {order.expireDate !== null && <span className="small">만료 {order.expireDate}</span>}
            <span className="spacer" />
            <button
              type="button"
              className="link"
              disabled={busy || isAmendLocked}
              onClick={() => onAmend(order)}
              aria-label={`조건주문 ${order.conditionalOrderId} 수정`}
            >
              수정
            </button>
            <button
              type="button"
              className="link"
              disabled={busy}
              onClick={() => setCancelTarget(order)}
              aria-label={`조건주문 ${order.conditionalOrderId} 취소`}
            >
              취소
            </button>
          </div>
          <ul className="conditional-legs small">
            <li>{describeLegRecord(order.first)}</li>
            {order.second !== null && <li>{describeLegRecord(order.second)}</li>}
          </ul>
        </article>
      ))}
      {cancelTarget !== null && (
        <div className="confirm-box" role="alertdialog" aria-label="조건주문 취소 확인">
          <p>
            {cancelTarget.type} 조건주문 {cancelTarget.conditionalOrderId}(
            {formatDecimal(cancelTarget.quantity)}주)를 취소합니다.
          </p>
          <div className="actions">
            <button type="button" disabled={busy} onClick={() => void confirmCancel()}>
              조건주문 취소
            </button>
            <button type="button" disabled={busy} onClick={() => setCancelTarget(null)}>
              돌아가기
            </button>
          </div>
        </div>
      )}
      {message !== null && (
        <p className="small" role="status">
          {message}
        </p>
      )}
    </section>
  )
}

// 토스 조회 응답에는 매매 방향이 없으므로 방향을 표시하지 않음(우리가 등록한 것도 조회 응답에는 없음)
function describeLegRecord(leg: ApiConditionLegRecord): string {
  const trigger =
    leg.triggerPrice === null
      ? '—'
      : formatMoney(leg.triggerPrice.amount, leg.triggerPrice.currency)
  const order =
    leg.orderPrice === null ? '시장가' : formatMoney(leg.orderPrice.amount, leg.orderPrice.currency)
  return `감시가 ${trigger} → 주문 ${order} · ${LEG_STATUS_LABEL[leg.status]}${leg.triggeredOrderId !== null ? ` · 주문번호 ${leg.triggeredOrderId}` : ''}`
}
