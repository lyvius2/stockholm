import { useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import type { ApiConditionalOrder } from '@renderer/generated/api-conditional-orders'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import type { OrderSide } from '@renderer/data/store/orderUi'
import { ConditionalOrderForm } from './ConditionalOrderForm'
import { ConditionalOrderList, conditionalOrdersQueryKey } from './ConditionalOrderList'

/** 조건주문 탭: 위는 등록·수정 폼, 아래는 이 종목의 열린 조건주문. 수정을 누르면 폼이 그 값으로 바뀜. */
export function ConditionalOrderPanel({
  symbol,
  side,
}: {
  readonly symbol: StreamSymbol
  readonly side: OrderSide
}) {
  const queryClient = useQueryClient()
  const [amendTarget, setAmendTarget] = useState<ApiConditionalOrder | null>(null)
  return (
    <div className="conditional-panel">
      <ConditionalOrderForm
        key={amendTarget?.conditionalOrderId ?? 'new'}
        symbol={symbol}
        side={side}
        amendTarget={amendTarget}
        onCancelAmend={() => setAmendTarget(null)}
        onChanged={() =>
          void queryClient.invalidateQueries({ queryKey: conditionalOrdersQueryKey(symbol) })
        }
      />
      <ConditionalOrderList symbol={symbol} onAmend={setAmendTarget} />
    </div>
  )
}
