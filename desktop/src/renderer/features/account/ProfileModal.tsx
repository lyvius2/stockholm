import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import type { ApiCredentialKind } from '@renderer/generated/api-credential-kind'
import type { ApiTotpEnrollment } from '@renderer/generated/api-totp-enrollment'
import type { ApiProfile } from '@renderer/generated/api-profile'
import type { ApiUser } from '@renderer/generated/api-user'
import { accountApi } from '@renderer/data/api/account'
import { assetsApi } from '@renderer/data/api/assets'
import { ApiError } from '@renderer/data/client/Client'
import { localClient } from '@renderer/data/client/LocalClient'
import { useSessionStore } from '@renderer/data/store/session'
import { CredentialRow } from '@renderer/features/setup/CredentialRow'
import { AppModal, VerticalTabs } from '@renderer/layout/AppModal'
import { Field } from '@renderer/shared/ui/Field'
import { StepUpGate, isStepUpRequired } from './StepUpGate'

type Tab = 'basic' | 'login' | 'keys' | 'privacy'
const TABS: ReadonlyArray<{ id: Tab; label: string }> = [
  { id: 'basic', label: '기본' },
  { id: 'login', label: '로그인 수단' },
  { id: 'keys', label: '연결(키)' },
  { id: 'privacy', label: '보안·개인정보' },
]

const TOSS_KIND: ApiCredentialKind = {
  kind: 'TOSS',
  group: 'BROKER',
  scope: 'USER',
  required: true,
  fields: ['CLIENT_ID', 'CLIENT_SECRET'],
  isSecret: true,
  isLlm: false,
}

function errorText(e: unknown): string {
  return e instanceof ApiError ? e.message : '데몬에 연결할 수 없습니다'
}

/**
 * 회원정보 변경 모달(F21 3장).
 * 저장은 항목 단위이고(전체 저장 없음), 비밀번호·TOTP·토스 키 교체는 재확인을 거침. 값은 다시 보이지 않음.
 */
export const ME_QUERY_KEY = ['me'] as const

interface StepUpControl {
  readonly steppedUpAt: number | null
  readonly onSteppedUp: (at: number) => void
  /** 데몬이 step-up 만료로 거부했을 때 TOTP 입력으로 되돌림. */
  readonly onExpired: () => void
}

export function ProfileModal({ user }: { readonly user: ApiUser }) {
  const [tab, setTab] = useState<Tab>('basic')
  const [steppedUpAt, setSteppedUpAt] = useState<number | null>(null)
  // 이메일·Slack 같은 개인정보는 로그인 전에도 보이는 세션 요약에 없어 본인 프로필을 따로 받음
  const profile = useQuery({
    queryKey: ME_QUERY_KEY,
    queryFn: () => accountApi(localClient).me(),
    retry: false,
  })
  const stepUp: StepUpControl = {
    steppedUpAt,
    onSteppedUp: setSteppedUpAt,
    onExpired: () => setSteppedUpAt(null),
  }
  return (
    <AppModal
      kind="profile"
      title={`👤 회원정보 · ${user.displayName}`}
      subtitle="항목마다 따로 저장"
    >
      {profile.isError ? (
        <p className="error">회원정보를 받지 못했습니다</p>
      ) : profile.data === undefined ? (
        <p className="placeholder">받는 중…</p>
      ) : (
        <div className="modal-columns">
          <VerticalTabs tabs={TABS} active={tab} onSelect={setTab} />
          <div className="modal-content">
            {tab === 'basic' && <BasicTab key={profile.dataUpdatedAt} user={profile.data} />}
            {tab === 'login' && <LoginTab user={profile.data} stepUp={stepUp} />}
            {tab === 'keys' && <KeysTab user={profile.data} stepUp={stepUp} />}
            {tab === 'privacy' && <PrivacyTab user={profile.data} />}
          </div>
        </div>
      )}
    </AppModal>
  )
}

function useProfileSaver() {
  const queryClient = useQueryClient()
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState<{ text: string; isError: boolean } | null>(null)
  async function save(
    user: ApiProfile,
    patch: Partial<Parameters<ReturnType<typeof accountApi>['updateProfile']>[0]>,
  ) {
    setBusy(true)
    setMessage(null)
    // 보내는 순간의 세대를 붙들어, 그 사이 로그아웃·다른 사용자 로그인이 있었으면 응답을 버림
    const generation = useSessionStore.getState().generation
    try {
      const updated = await accountApi(localClient).updateProfile({
        displayName: user.displayName,
        email: user.email,
        slackUserId: user.slackUserId,
        autoStopOnLogout: user.autoStopOnLogout,
        ...patch,
      })
      // 상단 바가 같은 사용자 요약을 보므로 세션의 사용자도 갱신(같은 세대·같은 사용자일 때만)
      if (!useSessionStore.getState().applyIfCurrent(generation, updated)) return
      queryClient.setQueryData(ME_QUERY_KEY, updated)
      setMessage({ text: '저장했습니다', isError: false })
    } catch (e) {
      setMessage({ text: errorText(e), isError: true })
    } finally {
      setBusy(false)
    }
  }
  return { save, busy, message }
}

function BasicTab({ user }: { readonly user: ApiProfile }) {
  const [displayName, setDisplayName] = useState(user.displayName)
  const [email, setEmail] = useState(user.email ?? '')
  const [slackUserId, setSlackUserId] = useState(user.slackUserId ?? '')
  const { save, busy, message } = useProfileSaver()
  return (
    <form
      className="step"
      onSubmit={(e) => {
        e.preventDefault()
        void save(user, {
          displayName: displayName.trim(),
          email: email.trim() || null,
          slackUserId: slackUserId.trim() || null,
        })
      }}
    >
      <Field
        label="표시 이름"
        hint="로그인 때 고르는 이름. 별도 ID 는 없음. 1~20자, 설치 안에서 유일"
        maxLength={20}
        value={displayName}
        onChange={(e) => setDisplayName(e.target.value)}
      />
      <div className="field">
        <span className="field-label">역할</span>
        <span>{user.role === 'ADMIN' ? 'admin · 바꿀 수 없음' : '구성원'}</span>
      </div>
      <Field
        label="이메일 (선택)"
        hint="relay 서버를 붙인 뒤 새 디바이스 등록·계정 복구의 보조 인증에만 씀"
        type="email"
        value={email}
        onChange={(e) => setEmail(e.target.value)}
      />
      <Field
        label="Slack 수신 계정 (선택)"
        hint="Slack 사용자 ID(U0…) 또는 표시 이름. 비밀값이 아님"
        value={slackUserId}
        onChange={(e) => setSlackUserId(e.target.value)}
      />
      <div className="field">
        <span className="field-label">가입일</span>
        <span>{dateLabel(user.createdAt)}</span>
      </div>
      {message !== null && (
        <p
          className={message.isError ? 'error' : 'small'}
          role={message.isError ? 'alert' : 'status'}
        >
          {message.text}
        </p>
      )}
      <div className="actions">
        <button type="submit" className="primary" disabled={busy || displayName.trim() === ''}>
          저장
        </button>
      </div>
    </form>
  )
}

function LoginTab({ user, stepUp }: { readonly user: ApiProfile; readonly stepUp: StepUpControl }) {
  return (
    <div className="step">
      <PasswordChange />
      <TotpReenroll isEnrolled={user.isTotpEnrolled} />
      <RecoveryCodes stepUp={stepUp} />
      <section className="subsection">
        <h3>패스키</h3>
        <p className="small">준비 중 — relay 서버 단계에서 등록·삭제를 엽니다.</p>
      </section>
    </div>
  )
}

function PasswordChange() {
  const [current, setCurrent] = useState('')
  const [next, setNext] = useState('')
  const [confirmation, setConfirmation] = useState('')
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState<{ text: string; isError: boolean } | null>(null)
  async function submit(e: React.FormEvent) {
    e.preventDefault()
    setBusy(true)
    setMessage(null)
    try {
      await accountApi(localClient).changePassword({
        currentPassword: current,
        newPassword: next,
        newPasswordConfirmation: confirmation,
      })
      setCurrent('')
      setNext('')
      setConfirmation('')
      setMessage({ text: '비밀번호를 바꿨습니다', isError: false })
    } catch (err) {
      setMessage({ text: errorText(err), isError: true })
    } finally {
      setBusy(false)
    }
  }
  return (
    <form className="subsection form-narrow" onSubmit={(e) => void submit(e)}>
      <h3>비밀번호 변경</h3>
      <Field
        label="현재 비밀번호"
        type="password"
        autoComplete="current-password"
        value={current}
        onChange={(e) => setCurrent(e.target.value)}
      />
      <Field
        label="새 비밀번호"
        hint="12자 이상"
        type="password"
        autoComplete="new-password"
        value={next}
        onChange={(e) => setNext(e.target.value)}
      />
      <Field
        label="새 비밀번호 확인"
        type="password"
        autoComplete="new-password"
        value={confirmation}
        onChange={(e) => setConfirmation(e.target.value)}
      />
      {message !== null && (
        <p
          className={message.isError ? 'error' : 'small'}
          role={message.isError ? 'alert' : 'status'}
        >
          {message.text}
        </p>
      )}
      <button
        type="submit"
        className="primary"
        disabled={busy || current === '' || next.length < 12 || next !== confirmation}
      >
        비밀번호 변경
      </button>
    </form>
  )
}

function TotpReenroll({ isEnrolled }: { readonly isEnrolled: boolean }) {
  const [currentCode, setCurrentCode] = useState('')
  const [enrollment, setEnrollment] = useState<ApiTotpEnrollment | null>(null)
  const [newCode, setNewCode] = useState('')
  const [showManualKey, setShowManualKey] = useState(false)
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState<{ text: string; isError: boolean } | null>(null)

  async function start(e: React.FormEvent) {
    e.preventDefault()
    setBusy(true)
    setMessage(null)
    try {
      setEnrollment(await accountApi(localClient).startTotp(currentCode))
      setCurrentCode('')
    } catch (err) {
      setMessage({ text: errorText(err), isError: true })
    } finally {
      setBusy(false)
    }
  }
  async function confirm(e: React.FormEvent) {
    e.preventDefault()
    setBusy(true)
    setMessage(null)
    try {
      await accountApi(localClient).confirmTotp(newCode)
      setEnrollment(null)
      setNewCode('')
      setMessage({ text: '인증 앱을 다시 등록했습니다. 옛 시드는 폐기됐습니다', isError: false })
    } catch (err) {
      setMessage({ text: errorText(err), isError: true })
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className="subsection form-narrow">
      <h3>TOTP</h3>
      <p className="small">{isEnrolled ? '등록됨' : '미등록'}</p>
      {enrollment === null ? (
        <form onSubmit={(e) => void start(e)} className="form-narrow">
          <Field
            label="현재 TOTP 6자리"
            hint="확인되면 새 QR 이 나오고, 새 코드를 확인하기 전까지 옛 시드가 유효함"
            inputMode="numeric"
            pattern="[0-9]{6}"
            autoComplete="one-time-code"
            value={currentCode}
            onChange={(e) => setCurrentCode(e.target.value)}
          />
          <button type="submit" disabled={busy || currentCode.length !== 6}>
            재등록 시작
          </button>
        </form>
      ) : (
        <form onSubmit={(e) => void confirm(e)} className="form-narrow">
          <img
            className="qr"
            alt="새 TOTP QR"
            src={`data:image/png;base64,${enrollment.totpQrPngBase64}`}
          />
          <button type="button" className="link" onClick={() => setShowManualKey((v) => !v)}>
            {showManualKey ? '수동 키 숨기기' : '수동 키 보기'}
          </button>
          {showManualKey && <code className="manual-key">{enrollment.totpManualKey}</code>}
          <Field
            label="새 코드 6자리"
            inputMode="numeric"
            pattern="[0-9]{6}"
            autoComplete="one-time-code"
            value={newCode}
            onChange={(e) => setNewCode(e.target.value)}
          />
          <div className="actions">
            <button type="submit" className="primary" disabled={busy || newCode.length !== 6}>
              확인
            </button>
            <button type="button" disabled={busy} onClick={() => setEnrollment(null)}>
              취소
            </button>
          </div>
        </form>
      )}
      {message !== null && (
        <p
          className={message.isError ? 'error' : 'small'}
          role={message.isError ? 'alert' : 'status'}
        >
          {message.text}
        </p>
      )}
    </section>
  )
}

function RecoveryCodes({ stepUp }: { readonly stepUp: StepUpControl }) {
  const [isArmed, setArmed] = useState(false)
  const [codes, setCodes] = useState<string[] | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  async function reissue() {
    setBusy(true)
    setError(null)
    try {
      setCodes((await accountApi(localClient).reissueRecoveryCodes()).codes)
    } catch (err) {
      // 데몬이 step-up 만료로 거부하면 TOTP 입력으로 돌아감
      if (isStepUpRequired(err)) stepUp.onExpired()
      setError(errorText(err))
    } finally {
      setBusy(false)
    }
  }
  return (
    <section className="subsection">
      <h3>복구 코드</h3>
      {codes !== null ? (
        <>
          <p className="small warn">
            새 복구 코드 8개입니다. 지금만 보이니 안전한 곳에 적어 두세요. 옛 코드는 모두
            무효입니다.
          </p>
          <ul className="recovery-codes" aria-label="복구 코드">
            {codes.map((code) => (
              <li key={code}>
                <code>{code}</code>
              </li>
            ))}
          </ul>
          <button type="button" onClick={() => setCodes(null)}>
            닫기
          </button>
        </>
      ) : !isArmed ? (
        <button type="button" onClick={() => setArmed(true)}>
          복구 코드 재발급
        </button>
      ) : (
        <StepUpGate
          reason="복구 코드를 다시 발급하려면"
          steppedUpAt={stepUp.steppedUpAt}
          onSteppedUp={stepUp.onSteppedUp}
        >
          <p className="small">재발급하면 옛 코드는 전부 무효가 됩니다.</p>
          {error !== null && (
            <p className="error" role="alert">
              {error}
            </p>
          )}
          <div className="actions">
            <button
              type="button"
              className="primary"
              disabled={busy}
              onClick={() => void reissue()}
            >
              재발급
            </button>
            <button type="button" disabled={busy} onClick={() => setArmed(false)}>
              취소
            </button>
          </div>
        </StepUpGate>
      )}
    </section>
  )
}

function KeysTab({ user, stepUp }: { readonly user: ApiProfile; readonly stepUp: StepUpControl }) {
  const [isReplacing, setReplacing] = useState(false)
  const queryClient = useQueryClient()
  const consent = useQuery({
    queryKey: ['assets', 'consent'] as const,
    queryFn: () => assetsApi(localClient).consent(),
    retry: false,
  })
  const [consentMessage, setConsentMessage] = useState<string | null>(null)

  // 토스 키 등록 뒤 tossKeyDecision 이 바뀌므로 프로필과 세션 요약을 다시 받음(요청 때 세대일 때만 반영)
  async function refreshMe() {
    const generation = useSessionStore.getState().generation
    const me = await accountApi(localClient)
      .me()
      .catch(() => null)
    if (me === null || !useSessionStore.getState().applyIfCurrent(generation, me)) return
    queryClient.setQueryData(ME_QUERY_KEY, me)
  }
  async function revokeConsent() {
    try {
      await assetsApi(localClient).revokeConsent()
      setConsentMessage('동의를 철회했습니다. 자산 조회가 꺼집니다')
      void queryClient.invalidateQueries({ queryKey: ['assets'] })
    } catch (e) {
      setConsentMessage(errorText(e))
    }
  }
  async function startConsent() {
    try {
      const start = await assetsApi(localClient).startConsent()
      window.open(start.authorizeUrl, '_blank', 'noopener')
      setConsentMessage('브라우저에서 동의를 마치면 데몬이 결과를 받습니다')
    } catch (e) {
      setConsentMessage(errorText(e))
    }
  }

  return (
    <div className="step">
      <section className="subsection">
        <h3>토스증권 키</h3>
        <p className="small">
          {user.tossKeyDecision === 'REGISTERED'
            ? '등록됨 · 값은 누구에게도 다시 보이지 않음'
            : '미등록(조회 제한 모드) · 등록하면 시세·계좌·주문이 열립니다'}
        </p>
        {!isReplacing ? (
          <button type="button" onClick={() => setReplacing(true)}>
            {user.tossKeyDecision === 'REGISTERED' ? '교체' : '지금 등록'}
          </button>
        ) : (
          <StepUpGate
            reason="토스 키를 바꾸려면"
            steppedUpAt={stepUp.steppedUpAt}
            onSteppedUp={stepUp.onSteppedUp}
          >
            <CredentialRow
              kind={TOSS_KIND}
              meta={undefined}
              verify={(fields) =>
                accountApi(localClient)
                  .replaceToss(fields)
                  .catch((e: unknown) => {
                    if (isStepUpRequired(e)) stepUp.onExpired()
                    throw e
                  })
              }
              onVerified={() => {
                setReplacing(false)
                void refreshMe()
              }}
            />
            <button type="button" onClick={() => setReplacing(false)}>
              취소
            </button>
          </StepUpGate>
        )}
      </section>
      <section className="subsection">
        <h3>금융결제원 동의</h3>
        <p className="small">
          {consent.data === undefined
            ? '상태를 받는 중…'
            : consent.data.status === 'ACTIVE'
              ? `동의 유효${consent.data.expiresAt === null ? '' : ` · 만료 ${dateLabel(consent.data.expiresAt)}`}`
              : '미동의'}
        </p>
        <div className="actions">
          <button type="button" onClick={() => void startConsent()}>
            {consent.data?.status === 'ACTIVE' ? '재동의' : '동의하기'}
          </button>
          {consent.data?.status === 'ACTIVE' && (
            <button type="button" onClick={() => void revokeConsent()}>
              동의 철회
            </button>
          )}
        </div>
        {consentMessage !== null && (
          <p className="small" role="status">
            {consentMessage}
          </p>
        )}
      </section>
    </div>
  )
}

function PrivacyTab({ user }: { readonly user: ApiProfile }) {
  const { save, busy, message } = useProfileSaver()
  return (
    <div className="step">
      <label className="toggle-row">
        <input
          type="checkbox"
          checked={user.autoStopOnLogout}
          disabled={busy}
          onChange={(e) => void save(user, { autoStopOnLogout: e.target.checked })}
        />
        <span>
          <b>로그아웃 시 자동화 정지</b>
          <span className="small">
            켜면 로그아웃하는 순간 내 자동화가 멈추고 다음 로그인 때 재개됩니다
          </span>
        </span>
      </label>
      <label className="toggle-row">
        <input type="checkbox" disabled checked={false} readOnly />
        <span>
          <b>개인 키 추가 암호화</b>
          <span className="small">
            준비 중 — 켜면 재부팅 후 내가 로그인하기 전까지 내 자동화가 멈춥니다
          </span>
        </span>
      </label>
      <section className="subsection">
        <h3>개인 데이터 LLM 전송 허용</h3>
        <p className="small">준비 중 — LLM 경로 설정(F22)과 함께 제공자별 스위치를 엽니다.</p>
      </section>
      {message !== null && (
        <p
          className={message.isError ? 'error' : 'small'}
          role={message.isError ? 'alert' : 'status'}
        >
          {message.text}
        </p>
      )}
    </div>
  )
}

function dateLabel(iso: string): string {
  return new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'medium' }).format(
    new Date(iso),
  )
}
