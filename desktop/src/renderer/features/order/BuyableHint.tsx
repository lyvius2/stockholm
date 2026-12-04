import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import type { ApiOrderTicket } from '@renderer/generated/api-order-ticket'
import { tradingApi } from '@renderer/data/api/trading'
import { localClient } from '@renderer/data/client/LocalClient'
import { formatDecimal, formatMoney } from '@renderer/shared/format/decimal'

interface BuyableHintProps {
  readonly ticket: ApiOrderTicket
  /** 입력한 지정가. 비었거나 숫자가 아니면 현재가로 계산함. */
  readonly price: string
  readonly currentPrice: string | null
  readonly disabled: boolean
  readonly onFill: (quantity: string) => void
}

/** 가격을 입력하는 동안 글자마다 묻지 않도록 기다리는 시간. */
export const BUYABLE_DEBOUNCE_MS = 400

const POSITIVE_DECIMAL = /^(?=.*[1-9])\d+(\.\d+)?$/

/**
 * 매수 모달의 수량 칸 아래 안내: 매수 가능 금액과 그 금액으로 살 수 있는 가장 많은 주수.
 * 주수는 데몬이 본인 계좌의 매수 가능 금액과 수수료율로 계산하며, 누르면 수량 칸에 채움.
 */
export function BuyableHint({ ticket, price, currentPrice, disabled, onFill }: BuyableHintProps) {
  const typed = price.trim()
  const basis = POSITIVE_DECIMAL.test(typed) ? typed : currentPrice
  const settled = useSettled(basis, BUYABLE_DEBOUNCE_MS)
  const { symbol, buyingPower } = ticket
  const buyable = useQuery({
    // 주문 뒤 매수 가능 금액이 바뀌면 다시 계산하도록 금액을 키에 넣음
    queryKey: ['orders', 'buyable', symbol.market, symbol.code, settled, buyingPower.amount],
    queryFn: () => tradingApi(localClient).buyableQuantity(symbol, settled ?? ''),
    enabled: settled !== null,
    retry: false,
  })
  return (
    <span className="field-hint">
      매수 가능 {formatMoney(buyingPower.amount, buyingPower.currency)}
      {buyable.isSuccess && (
        <>
          {' · '}
          <button
            type="button"
            className="link"
            disabled={disabled}
            title="이 수량을 수량 칸에 채웁니다"
            onClick={() => onFill(buyable.data.quantity)}
          >
            최대 {formatDecimal(buyable.data.quantity)}주
          </button>
        </>
      )}
    </span>
  )
}

/** 값이 [delayMs] 동안 바뀌지 않았을 때만 따라가는 값. 처음 값은 바로 씀. */
function useSettled<T>(value: T, delayMs: number): T {
  const [settled, setSettled] = useState(value)
  useEffect(() => {
    const timer = window.setTimeout(() => setSettled(value), delayMs)
    return () => window.clearTimeout(timer)
  }, [value, delayMs])
  return settled
}
