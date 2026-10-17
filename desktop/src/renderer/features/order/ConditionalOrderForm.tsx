import { useRef, useState } from 'react'
import type { ApiConditionalOrderPlacement } from '@renderer/generated/api-conditional-order-placement'
import type {
  ApiConditionLeg,
  ApiConditionalOrderRequest,
  Side,
  Type as ConditionalType,
} from '@renderer/generated/api-conditional-order-request'
import type { ApiConditionalOrder } from '@renderer/generated/api-conditional-orders'
import { tradingApi } from '@renderer/data/api/trading'
import { ApiError } from '@renderer/data/client/Client'
import { localClient } from '@renderer/data/client/LocalClient'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import { pendingKey, useOrderUiStore, type OrderSide } from '@renderer/data/store/orderUi'
import { formatDecimal, formatMoney } from '@renderer/shared/format/decimal'
import { newUlid } from '@renderer/shared/id/ulid'
import { CONDITIONAL_TYPE_LABEL, PLACEMENT_STATE_LABEL } from './conditionalLabels'

/** 만료일 기본값: 오늘(KST)부터 30일 뒤. 토스 문서에 상한이 없어 사용자가 고치게 둠 [제안]. */
export const DEFAULT_EXPIRY_DAYS = 30

interface LegInput {
  readonly side: Side
  readonly triggerPrice: string
  readonly orderPrice: string
}

interface ConditionalOrderFormProps {
  readonly symbol: StreamSymbol
  /** 모달을 연 방향. SINGLE 의 기본 방향이 됨. */
  readonly side: OrderSide
  /** 수정할 조건주문. 있으면 폼이 그 값으로 채워지고 등록 대신 수정을 보냄. */
  readonly amendTarget: ApiConditionalOrder | null
  readonly onCancelAmend: () => void
  readonly onChanged: () => void
}

interface Confirmation {
  readonly request: ApiConditionalOrderRequest
  readonly notes: readonly string[]
}

const SIDE_LABEL: Record<Side, string> = { BUY: '매수', SELL: '매도' }
const EMPTY_LEG = (side: Side): LegInput => ({ side, triggerPrice: '', orderPrice: '' })

function kstToday(): string {
  return new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date())
}

function plusDays(isoDate: string, days: number): string {
  const date = new Date(`${isoDate}T00:00:00Z`)
  date.setUTCDate(date.getUTCDate() + days)
  return date.toISOString().slice(0, 10)
}

/** 타입이 정하는 방향: SINGLE 은 고른 방향, OCO 는 둘 다 매도, OTO 는 매수 뒤 매도. */
function sidesFor(type: ConditionalType, single: Side): readonly [Side, Side] {
  if (type === 'OCO') return ['SELL', 'SELL']
  if (type === 'OTO') return ['BUY', 'SELL']
  return [single, 'SELL']
}

function legOf(record: ApiConditionalOrder['first'] | null, fallback: Side): LegInput {
  return {
    side: fallback,
    triggerPrice: record?.triggerPrice?.amount ?? '',
    orderPrice: record?.orderPrice?.amount ?? '',
  }
}

const isPrice = (text: string) => /^\d+(\.\d+)?$/.test(text) && !/^0+(\.0+)?$/.test(text)

/**
 * 조건주문 등록·수정 폼(F1 조건 주문 탭). 지정가만, 항상 확인 창을 거침.
 * 가드레일은 데몬이 등록·수정 순간에 보고, 확인을 요구하면(428) 확인 창에 노트가 붙음.
 * 멱등 키는 제출마다 한 번 만들고 확인 뒤 다시 보낼 때도 같은 값을 씀.
 */
export function ConditionalOrderForm({
  symbol,
  side,
  amendTarget,
  onCancelAmend,
  onChanged,
}: ConditionalOrderFormProps) {
  const currency = symbol.market === 'KR' ? 'KRW' : 'USD'
  const initialType: ConditionalType = amendTarget?.type ?? 'SINGLE'
  const initialSides = sidesFor(initialType, side)
  const [type, setType] = useState<ConditionalType>(initialType)
  const [quantity, setQuantity] = useState(amendTarget?.quantity ?? '')
  const [expireDate, setExpireDate] = useState(
    amendTarget?.expireDate ?? plusDays(kstToday(), DEFAULT_EXPIRY_DAYS),
  )
  const [first, setFirst] = useState<LegInput>(
    amendTarget ? legOf(amendTarget.first, initialSides[0]) : EMPTY_LEG(initialSides[0]),
  )
  const [second, setSecond] = useState<LegInput>(
    amendTarget ? legOf(amendTarget.second, initialSides[1]) : EMPTY_LEG(initialSides[1]),
  )
  const [confirmation, setConfirmation] = useState<Confirmation | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<{ text: string; isLocking: boolean } | null>(null)
  const [result, setResult] = useState<ApiConditionalOrderPlacement | null>(null)
  const [unresolved, setUnresolved] = useState<ApiConditionalOrderRequest | null>(null)
  const submissionKey = useRef<string | null>(null)

  const hasSecond = type !== 'SINGLE'
  const isInputLocked = busy || result !== null || unresolved !== null
  const isSubmitLocked = isInputLocked || error?.isLocking === true

  function changeType(next: ConditionalType) {
    const [firstSide, secondSide] = sidesFor(next, side)
    setType(next)
    setFirst((leg) => ({ ...leg, side: firstSide }))
    setSecond((leg) => ({ ...leg, side: secondSide }))
    onInputChanged()
  }

  function onInputChanged() {
    setError(null)
    setConfirmation(null)
    if (unresolved === null) submissionKey.current = null
  }

  function validate(): string | null {
    if (!/^\d+$/.test(quantity.trim()) || /^0+$/.test(quantity.trim()))
      return '수량은 1주 이상 정수여야 합니다'
    if (!/^\d{4}-\d{2}-\d{2}$/.test(expireDate)) return '만료일은 YYYY-MM-DD 꼴이어야 합니다'
    if (expireDate < kstToday()) return '만료일은 오늘 이후여야 합니다'
    if (!isPrice(first.triggerPrice) || !isPrice(first.orderPrice))
      return '첫 조건의 감시가·주문 가격은 0보다 큰 숫자여야 합니다'
    if (hasSecond && (!isPrice(second.triggerPrice) || !isPrice(second.orderPrice)))
      return '둘째 조건의 감시가·주문 가격은 0보다 큰 숫자여야 합니다'
    if (type === 'OCO' && Number(first.triggerPrice) <= Number(second.triggerPrice))
      return 'OCO 의 첫 감시가(익절)는 둘째 감시가(손절)보다 높아야 합니다'
    return null
  }

  function buildRequest(confirmedRules: string[] = []): ApiConditionalOrderRequest {
    submissionKey.current ??= newUlid()
    const toLeg = (leg: LegInput): ApiConditionLeg => ({
      side: leg.side,
      triggerPrice: { amount: leg.triggerPrice.trim(), currency },
      orderPrice: { amount: leg.orderPrice.trim(), currency },
    })
    return {
      clientOrderId: submissionKey.current,
      symbol,
      type,
      quantity: quantity.trim(),
      expireDate,
      first: toLeg(first),
      ...(hasSecond ? { second: toLeg(second) } : {}),
      confirmedRules,
    }
  }

  function submit() {
    const problem = validate()
    if (problem !== null) {
      setError({ text: problem, isLocking: false })
      return
    }
    setError(null)
    setConfirmation({ request: buildRequest(), notes: [] })
  }

  function confirmAndSend() {
    if (confirmation === null) return
    const rules = confirmation.notes.map((note) => note.split(':')[0]?.trim() ?? note)
    void send({ ...confirmation.request, confirmedRules: rules })
  }

  async function send(request: ApiConditionalOrderRequest) {
    const key = pendingKey('conditional', request.clientOrderId)
    useOrderUiStore.getState().begin({ kind: 'conditional', key, request, state: 'sending' })
    setBusy(true)
    setError(null)
    try {
      const api = tradingApi(localClient)
      const placement =
        amendTarget === null
          ? await api.registerConditional(request)
          : await api.amendConditional(amendTarget.conditionalOrderId, request)
      useOrderUiStore.getState().resolve(key)
      submissionKey.current = null
      setUnresolved(null)
      setConfirmation(null)
      setResult(placement)
      onChanged()
    } catch (e) {
      // 데몬이 답했으면 요청은 기록돼 있으므로 보내는 중 상태를 풂. 답이 없으면 같은 키로만 다시 확인함
      useOrderUiStore.getState().resolve(key)
      if (!(e instanceof ApiError)) {
        setUnresolved(request)
        setConfirmation(null)
        setError({
          text: '응답을 받지 못했습니다. 등록됐을 수 있으니 같은 요청으로 결과를 확인하세요.',
          isLocking: false,
        })
        return
      }
      setUnresolved(null)
      if (e.status === 428 && e.code === 'ConfirmationRequiredException') {
        setConfirmation({ request, notes: e.details.notes ?? [] })
      } else if (e.code === 'GuardrailViolationException') {
        setError({
          text: `가드레일이 막았습니다: ${(e.details.violations ?? [e.message]).join(' · ')}`,
          isLocking: true,
        })
      } else {
        setError({ text: e.message, isLocking: false })
      }
    } finally {
      setBusy(false)
    }
  }

  const actionLabel = amendTarget === null ? '조건주문 등록' : '조건주문 수정'
  return (
    <div className="conditional-form" aria-label={actionLabel}>
      {amendTarget !== null && (
        <p className="small" role="status">
          조건주문 {amendTarget.conditionalOrderId} 수정 중 · 토스는 수정에 새 번호를 발급함
        </p>
      )}
      <div className="order-form">
        <label className="field">
          <span className="field-label">타입</span>
          <select
            value={type}
            disabled={isInputLocked || amendTarget !== null}
            onChange={(e) => changeType(e.target.value as ConditionalType)}
          >
            {(Object.keys(CONDITIONAL_TYPE_LABEL) as ConditionalType[]).map((option) => (
              <option key={option} value={option}>
                {CONDITIONAL_TYPE_LABEL[option]}
              </option>
            ))}
          </select>
        </label>
        <div className="field-row">
          <label className="field">
            <span className="field-label">수량 (주)</span>
            <input
              inputMode="numeric"
              value={quantity}
              disabled={isInputLocked}
              onChange={(e) => {
                setQuantity(e.target.value)
                onInputChanged()
              }}
            />
          </label>
          <label className="field">
            <span className="field-label">만료일</span>
            <input
              type="date"
              value={expireDate}
              min={kstToday()}
              disabled={isInputLocked}
              onChange={(e) => {
                setExpireDate(e.target.value)
                onInputChanged()
              }}
            />
          </label>
        </div>
        <LegFields
          title={type === 'OCO' ? '첫 조건 (익절)' : type === 'OTO' ? '첫 조건 (매수)' : '조건'}
          leg={first}
          currency={currency}
          canChooseSide={type === 'SINGLE'}
          disabled={isInputLocked}
          onChange={(leg) => {
            setFirst(leg)
            onInputChanged()
          }}
        />
        {hasSecond && (
          <LegFields
            title={type === 'OCO' ? '둘째 조건 (손절)' : '둘째 조건 (매도)'}
            leg={second}
            currency={currency}
            canChooseSide={false}
            disabled={isInputLocked}
            onChange={(leg) => {
              setSecond(leg)
              onInputChanged()
            }}
          />
        )}
      </div>

      {error !== null && (
        <p className="warn" role="alert">
          {error.text}
        </p>
      )}
      {result !== null && (
        <p className="order-result" role="status">
          {PLACEMENT_STATE_LABEL[result.state]}
          {result.conditionalOrderId !== null && ` · 조건주문번호 ${result.conditionalOrderId}`}
        </p>
      )}

      {unresolved !== null && result === null && (
        <div className="actions">
          <button type="button" disabled={busy} onClick={() => void send(unresolved)}>
            같은 요청으로 결과 확인
          </button>
        </div>
      )}

      {confirmation !== null && result === null && unresolved === null && (
        <div className="confirm-box" role="alertdialog" aria-label="조건주문 확인">
          <p>
            {CONDITIONAL_TYPE_LABEL[type]} · {formatDecimal(quantity.trim())}주 · 만료 {expireDate}
          </p>
          <ul className="confirm-legs">
            <li>{describeLeg(first, currency)}</li>
            {hasSecond && <li>{describeLeg(second, currency)}</li>}
          </ul>
          {confirmation.notes.length > 0 && (
            <ul className="confirm-notes">
              {confirmation.notes.map((note) => (
                <li key={note}>{note}</li>
              ))}
            </ul>
          )}
          <div className="actions">
            <button type="button" disabled={busy} onClick={confirmAndSend}>
              {confirmation.notes.length > 0 ? `확인하고 ${actionLabel}` : actionLabel}
            </button>
            <button type="button" disabled={busy} onClick={() => setConfirmation(null)}>
              돌아가기
            </button>
          </div>
        </div>
      )}

      {confirmation === null && result === null && unresolved === null && (
        <div className="actions order-actions">
          <button type="button" className="primary" disabled={isSubmitLocked} onClick={submit}>
            {actionLabel}
          </button>
          {amendTarget !== null && (
            <button type="button" disabled={busy} onClick={onCancelAmend}>
              수정 취소
            </button>
          )}
        </div>
      )}
      {result !== null && amendTarget !== null && (
        <div className="actions">
          <button type="button" onClick={onCancelAmend}>
            새 조건주문
          </button>
        </div>
      )}
      <p className="small">
        조건주문은 지정가만 받고, 감시와 발동은 토스 서버가 합니다. 가드레일은 등록·수정 순간에만
        거치며, OCO·OTO 는 종목당 1개입니다.
      </p>
    </div>
  )
}

function describeLeg(leg: LegInput, currency: string): string {
  return `${SIDE_LABEL[leg.side]} · 감시가 ${formatMoney(leg.triggerPrice.trim(), currency)} → 주문 가격 ${formatMoney(leg.orderPrice.trim(), currency)}`
}

function LegFields({
  title,
  leg,
  currency,
  canChooseSide,
  disabled,
  onChange,
}: {
  readonly title: string
  readonly leg: LegInput
  readonly currency: string
  readonly canChooseSide: boolean
  readonly disabled: boolean
  readonly onChange: (leg: LegInput) => void
}) {
  return (
    <fieldset className="leg-fields">
      <legend>{title}</legend>
      <div className="field-row">
        <label className="field">
          <span className="field-label">방향</span>
          <select
            value={leg.side}
            disabled={disabled || !canChooseSide}
            aria-label={`${title} 방향`}
            onChange={(e) => onChange({ ...leg, side: e.target.value as Side })}
          >
            <option value="BUY">매수</option>
            <option value="SELL">매도</option>
          </select>
        </label>
        <label className="field">
          <span className="field-label">감시가 ({currency})</span>
          <input
            inputMode="decimal"
            aria-label={`${title} 감시가`}
            value={leg.triggerPrice}
            disabled={disabled}
            onChange={(e) => onChange({ ...leg, triggerPrice: e.target.value })}
          />
        </label>
        <label className="field">
          <span className="field-label">주문 가격 ({currency})</span>
          <input
            inputMode="decimal"
            aria-label={`${title} 주문 가격`}
            value={leg.orderPrice}
            disabled={disabled}
            onChange={(e) => onChange({ ...leg, orderPrice: e.target.value })}
          />
        </label>
      </div>
    </fieldset>
  )
}
