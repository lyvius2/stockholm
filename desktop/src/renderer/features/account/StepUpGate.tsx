import { useEffect, useState, type ReactNode } from 'react'
import { sessionApi } from '@renderer/data/api/session'
import { ApiError } from '@renderer/data/client/Client'
import { localClient } from '@renderer/data/client/LocalClient'
import { Field } from '@renderer/shared/ui/Field'

/** 데몬의 step-up 유효 시간과 같음(5분). 화면은 그 안에서는 다시 묻지 않음. */
export const STEP_UP_VALIDITY_MS = 5 * 60_000

interface StepUpGateProps {
  readonly reason: string
  readonly steppedUpAt: number | null
  readonly onSteppedUp: (at: number) => void
  readonly children: ReactNode
  readonly now?: () => number
}

/**
 * 민감 명령 앞의 TOTP 재확인 카드.
 * 5분 안에 다시 쓰면 묻지 않음. 데몬도 같은 유효 시간으로 거부하므로 화면 기억은 편의일 뿐임.
 */
export function StepUpGate({
  reason,
  steppedUpAt,
  onSteppedUp,
  children,
  now = Date.now,
}: StepUpGateProps) {
  const [code, setCode] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [, setTick] = useState(0)
  const remaining = steppedUpAt === null ? 0 : STEP_UP_VALIDITY_MS - (now() - steppedUpAt)
  const isFresh = remaining > 0
  // 만료 순간에 다시 그려 TOTP 입력으로 돌아감(렌더 때만 계산하면 모달을 오래 열어 놓은 뒤에는 돌아오지 못함)
  useEffect(() => {
    if (!isFresh) return undefined
    const timer = setTimeout(() => setTick((t) => t + 1), remaining)
    return () => clearTimeout(timer)
  }, [isFresh, remaining])
  if (isFresh) return <>{children}</>

  async function submit(e: React.FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      await sessionApi(localClient).stepUp(code)
      setCode('')
      onSteppedUp(now())
    } catch (err) {
      setError(err instanceof ApiError ? err.message : '데몬에 연결할 수 없습니다')
    } finally {
      setBusy(false)
    }
  }

  return (
    <form className="form-narrow step-up" onSubmit={(e) => void submit(e)}>
      <p className="lead">{reason} 인증 앱의 6자리를 입력하세요. 5분 동안 유효합니다.</p>
      <Field
        label="TOTP 6자리"
        inputMode="numeric"
        pattern="[0-9]{6}"
        autoComplete="one-time-code"
        value={code}
        onChange={(e) => setCode(e.target.value)}
      />
      {error !== null && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      <button type="submit" className="primary" disabled={busy || code.length !== 6}>
        확인
      </button>
    </form>
  )
}

/** 데몬이 step-up 없음·만료로 거부한 응답인지. 그러면 호출자는 다시 묻는 상태로 돌아감. */
export function isStepUpRequired(error: unknown): boolean {
  return error instanceof ApiError && error.status === 403
}
