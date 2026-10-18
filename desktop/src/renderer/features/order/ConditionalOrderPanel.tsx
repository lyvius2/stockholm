import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import type { ApiConditionalOrder } from '@renderer/generated/api-conditional-orders'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import { usePendingConditional, type OrderSide } from '@renderer/data/store/orderUi'
import { ConditionalOrderForm } from './ConditionalOrderForm'
import { ConditionalOrderList, conditionalOrdersQueryKey } from './ConditionalOrderList'

/**
 * 조건주문 탭: 위는 등록·수정 폼, 아래는 이 종목의 열린 조건주문. 수정을 누르면 폼이 그 값으로 바뀜.
 * 보내는 중·결과 모름 요청이 있으면 그 요청이 폼을 차지하고 수정 대상은 바꿀 수 없음.
 */
export function ConditionalOrderPanel({
  symbol,
  side,
}: {
  readonly symbol: StreamSymbol
  readonly side: OrderSide
}) {
  const queryClient = useQueryClient()
  const pending = usePendingConditional(symbol)
  const [amendTarget, setAmendTarget] = useState<ApiConditionalOrder | null>(null)
  return (
    <div className="conditional-panel">
      <ConditionalOrderForm
        // 보내는 중에 key 가 바뀌면 폼이 다시 마운트돼 결과를 잃으므로 수정 대상으로만 구분함
        key={amendTarget?.conditionalOrderId ?? 'new'}
        symbol={symbol}
        side={side}
        amendTarget={pending === undefined ? amendTarget : null}
        pending={pending}
        onCancelAmend={() => setAmendTarget(null)}
        onChanged={() =>
          void queryClient.invalidateQueries({ queryKey: conditionalOrdersQueryKey(symbol) })
        }
      />
      <ConditionalOrderList
        symbol={symbol}
        isAmendLocked={pending !== undefined}
        onAmend={setAmendTarget}
      />
    </div>
  )
}
