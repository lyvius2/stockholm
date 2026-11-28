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
import {
  pendingKey,
  useOrderUiStore,
  type OrderSide,
  type PendingConditional,
} from '@renderer/data/store/orderUi'
import { formatDecimal, formatMoney } from '@renderer/shared/format/decimal'
import { newUlid } from '@renderer/shared/id/ulid'
import { CONDITIONAL_TYPE_LABEL, PLACEMENT_STATE_LABEL } from './conditionalLabels'

/** 만료일 기본값: 오늘(KST)부터 30일 뒤. 토스 문서에 상한이 없으므로 사용자가 고칠 수 있게 함 [제안]. */
export const DEFAULT_EXPIRY_DAYS = 30

/** 방향 ''은 아직 고르지 않은 상태. 조회 응답에 방향이 없는 SINGLE을 수정할 때만 생김. */
interface LegInput {
  readonly side: Side | ''
  readonly triggerPrice: string
  readonly orderPrice: string
}

interface ConditionalOrderFormProps {
  readonly symbol: StreamSymbol
  /** 모달을 연 방향. SINGLE의 기본 방향이 됨. */
  readonly side: OrderSide
  /** 수정할 조건주문. 있으면 폼이 그 값으로 채워지고 등록 대신 수정을 보냄. */
  readonly amendTarget: ApiConditionalOrder | null
  /** 이 종목에 보내는 중·결과 모름 요청이 있으면 그 요청으로 폼을 채우고 같은 키로만 다시 보냄. */
  readonly pending: PendingConditional | undefined
  readonly onCancelAmend: () => void
  readonly onChanged: () => void
}

interface Confirmation {
  readonly request: ApiConditionalOrderRequest
  readonly notes: readonly string[]
}

const SIDE_LABEL: Record<Side | '', string> = { BUY: '매수', SELL: '매도', '': '방향 미선택' }
const EMPTY_LEG = (side: Side): LegInput => ({ side, triggerPrice: '', orderPrice: '' })

function kstToday(): string {
  return new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date())
}

function plusDays(isoDate: string, days: number): string {
  const date = new Date(`${isoDate}T00:00:00Z`)
  date.setUTCDate(date.getUTCDate() + days)
  return date.toISOString().slice(0, 10)
}

/** 타입이 정하는 방향: SINGLE은 고른 방향, OCO는 둘 다 매도, OTO는 매수 뒤 매도. */
function sidesFor(type: ConditionalType, single: Side): readonly [Side, Side] {
  if (type === 'OCO') return ['SELL', 'SELL']
  if (type === 'OTO') return ['BUY', 'SELL']
  return [single, 'SELL']
}

// 토스 조회 응답에는 매매 방향이 없음. 타입이 방향을 정하는 OCO·OTO는 그대로 쓰고, SINGLE은 사람이 고를 수 있게 비워 놓음
function legOf(record: ApiConditionalOrder['first'] | null, side: Side | ''): LegInput {
  return {
    side,
    triggerPrice: record?.triggerPrice?.amount ?? '',
    orderPrice: record?.orderPrice?.amount ?? '',
  }
}

function legFromRequest(leg: ApiConditionLeg | undefined, side: Side | ''): LegInput {
  return {
    side: leg?.side ?? side,
    triggerPrice: leg?.triggerPrice.amount ?? '',
    orderPrice: leg?.orderPrice.amount ?? '',
  }
}

const isPrice = (text: string) => /^\d+(\.\d+)?$/.test(text) && !/^0+(\.0+)?$/.test(text)

/**
 * 조건주문 등록·수정 폼(F1 조건 주문 탭). 지정가만, 항상 확인 창을 거침.
 * 가드레일은 데몬이 등록·수정 순간에 보고, 확인을 요구하면(428) 확인 창에 노트가 붙음.
 * 멱등 키는 제출마다 한 번 만들고 확인 뒤 다시 보낼 때도 같은 값을 사용함.
 */
export function ConditionalOrderForm({
  symbol,
  side,
  amendTarget,
  pending,
  onCancelAmend,
  onChanged,
}: ConditionalOrderFormProps) {
  const currency = symbol.market === 'KR' ? 'KRW' : 'USD'
  // 폼의 초기값: 결과를 모르는 요청이 있으면 그 요청, 수정이면 조회 값, 아니면 빈 폼
  const resumed = pending?.request
  const initialType: ConditionalType = resumed?.type ?? amendTarget?.type ?? 'SINGLE'
  const initialSides = sidesFor(initialType, side)
  const amendTargetId = pending?.amendTargetId ?? amendTarget?.conditionalOrderId ?? null
  const isAmend = amendTargetId !== null
  // SINGLE 수정은 조회 응답에 방향이 없으므로 사람이 골라야 함
  const singleAmendSide: Side | '' = isAmend && initialType === 'SINGLE' ? '' : initialSides[0]
  const [type, setType] = useState<ConditionalType>(initialType)
  const [quantity, setQuantity] = useState(resumed?.quantity ?? amendTarget?.quantity ?? '')
  const [expireDate, setExpireDate] = useState(
    resumed?.expireDate ?? amendTarget?.expireDate ?? plusDays(kstToday(), DEFAULT_EXPIRY_DAYS),
  )
  const [first, setFirst] = useState<LegInput>(() =>
    resumed
      ? legFromRequest(resumed.first, singleAmendSide)
      : amendTarget
        ? legOf(amendTarget.first, singleAmendSide)
        : EMPTY_LEG(initialSides[0]),
  )
  const [second, setSecond] = useState<LegInput>(() =>
    resumed
      ? legFromRequest(resumed.second, initialSides[1])
      : amendTarget
        ? legOf(amendTarget.second, initialSides[1])
        : EMPTY_LEG(initialSides[1]),
  )
  const [confirmation, setConfirmation] = useState<Confirmation | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<{ text: string; isLocking: boolean } | null>(null)
  const [result, setResult] = useState<ApiConditionalOrderPlacement | null>(null)
  // 결과를 모르는 요청은 store에 있고, 폼은 그 요청을 같은 키로만 다시 보냄
  const unresolved = pending?.state === 'unresolved' ? pending.request : null
  const isSendingElsewhere = pending?.state === 'sending' && !busy
  const submissionKey = useRef<string | null>(resumed?.clientOrderId ?? null)

  const hasSecond = type !== 'SINGLE'
  const isInputLocked = busy || isSendingElsewhere || result !== null || unresolved !== null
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
    if (first.side === '')
      return 'SINGLE 조건의 매매 방향을 고르세요(토스 조회 결과에는 방향이 없습니다)'
    if (!/^\d+$/.test(quantity.trim()) || /^0+$/.test(quantity.trim()))
      return '수량은 1주 이상 정수여야 합니다'
    if (!/^\d{4}-\d{2}-\d{2}$/.test(expireDate)) return '만료일은 YYYY-MM-DD 형식이어야 합니다'
    if (expireDate < kstToday()) return '만료일은 오늘 이후여야 합니다'
    if (!isPrice(first.triggerPrice) || !isPrice(first.orderPrice))
      return '첫 번째 조건의 감시가와 주문 가격은 0보다 큰 숫자여야 합니다'
    if (hasSecond && (!isPrice(second.triggerPrice) || !isPrice(second.orderPrice)))
      return '두 번째 조건의 감시가와 주문 가격은 0보다 큰 숫자여야 합니다'
    if (type === 'OCO' && Number(first.triggerPrice) <= Number(second.triggerPrice))
      return 'OCO의 첫 번째 감시가(익절)는 두 번째 감시가(손절)보다 높아야 합니다'
    return null
  }

  function buildRequest(confirmedRules: string[] = []): ApiConditionalOrderRequest {
    submissionKey.current ??= newUlid()
    const toLeg = (leg: LegInput): ApiConditionLeg => ({
      // validate가 먼저 막으므로 여기에는 ''이 오지 않음
      side: leg.side === '' ? 'SELL' : leg.side,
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
    useOrderUiStore
      .getState()
      .begin({ kind: 'conditional', key, request, amendTargetId, state: 'sending' })
    setBusy(true)
    setError(null)
    try {
      const api = tradingApi(localClient)
      const placement =
        amendTargetId === null
          ? await api.registerConditional(request)
          : await api.amendConditional(amendTargetId, request)
      useOrderUiStore.getState().resolve(key)
      submissionKey.current = null
      setConfirmation(null)
      setResult(placement)
      onChanged()
    } catch (e) {
      if (!(e instanceof ApiError)) {
        // 데몬이 받았는지 모름. store에 남겨 탭 전환·모달 닫힘 뒤에도 같은 키로만 다시 확인함
        useOrderUiStore.getState().markUnresolved(key)
        setConfirmation(null)
        setError({
          text: '응답이 오지 않았습니다. 조건주문이 등록됐을 수 있으니 같은 요청으로 다시 보내 결과를 확인하세요.',
          isLocking: false,
        })
        return
      }
      // 데몬이 답했으면 요청은 나가지 않았거나 기록돼 있으므로 보내는 중 상태를 해제함
      useOrderUiStore.getState().resolve(key)
      if (e.status === 428 && e.code === 'ConfirmationRequiredException') {
        setConfirmation({ request, notes: e.details.notes ?? [] })
      } else if (e.code === 'GuardrailViolationException') {
        // 확인 창을 닫아 같은 요청이 다시 나가지 않게 함. 입력을 고치면 잠금이 풀림
        setConfirmation(null)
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

  const actionLabel = isAmend ? '조건주문 수정' : '조건주문 등록'
  return (
    <div className="conditional-form" aria-label={actionLabel}>
      {isAmend && (
        <p className="small" role="status">
          조건주문 {amendTargetId} 수정 중 · 토스는 수정하면 새 번호를 발급합니다
        </p>
      )}
      {isSendingElsewhere && (
        <p className="small" role="status">
          조건주문 요청을 보내는 중입니다. 결과가 올 때까지 기다리세요
        </p>
      )}
      <div className="order-form">
        <label className="field">
          <span className="field-label">타입</span>
          <select
            value={type}
            disabled={isInputLocked || isAmend}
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
          title={
            type === 'OCO' ? '첫 번째 조건 (익절)' : type === 'OTO' ? '첫 번째 조건 (매수)' : '조건'
          }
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
            title={type === 'OCO' ? '두 번째 조건 (손절)' : '두 번째 조건 (매도)'}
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
            <button type="button" disabled={isSubmitLocked} onClick={confirmAndSend}>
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
          {isAmend && (
            <button type="button" disabled={busy} onClick={onCancelAmend}>
              수정 취소
            </button>
          )}
        </div>
      )}
      {result !== null && isAmend && (
        <div className="actions">
          <button type="button" onClick={onCancelAmend}>
            새 조건주문
          </button>
        </div>
      )}
      <p className="small">
        조건주문은 지정가로만 낼 수 있고, 감시와 발동은 토스 서버가 합니다. 가드레일은 등록·수정하는
        순간에만 거치며, OCO·OTO는 종목당 하나만 둘 수 있습니다.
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
            onChange={(e) => onChange({ ...leg, side: e.target.value as Side | '' })}
          >
            {leg.side === '' && <option value="">방향 선택</option>}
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
