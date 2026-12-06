import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import type { ApiCredentialKind } from '@renderer/generated/api-credential-kind'
import type { ApiUser } from '@renderer/generated/api-user'
import { adminApi } from '@renderer/data/api/admin'
import { ApiError } from '@renderer/data/client/Client'
import { localClient } from '@renderer/data/client/LocalClient'
import { accountApi } from '@renderer/data/api/account'
import { useAppModalsStore } from '@renderer/data/store/appModals'
import { useSessionStore } from '@renderer/data/store/session'
import { ME_QUERY_KEY } from '@renderer/features/account/ProfileModal'
import { StepUpGate, isStepUpRequired } from '@renderer/features/account/StepUpGate'
import { CredentialRow } from '@renderer/features/setup/CredentialRow'
import { AppModal, VerticalTabs } from '@renderer/layout/AppModal'

type Tab = 'members' | 'keys'
const TABS: ReadonlyArray<{ id: Tab; label: string }> = [
  { id: 'members', label: '회원 관리' },
  { id: 'keys', label: '공유 키' },
]
const MEMBERS_QUERY_KEY = ['admin', 'members'] as const
const CREDENTIALS_QUERY_KEY = ['admin', 'credentials'] as const
const CATALOG_QUERY_KEY = ['setup', 'catalog'] as const
/** 설치 한 곳의 최대 인원. 데몬도 같은 수로 막음. */
const MAX_MEMBERS = 4

const GROUP_LABELS: Record<string, string> = {
  LLM: 'LLM',
  DISCLOSURE: '공시',
  MARKET_DATA: '시장 데이터',
  NEWS: '뉴스·커뮤니티',
  PUBLIC_DATA: '공공',
  NOTIFICATION: '알림',
  KFTC: '금융결제원',
  CACHE: '캐시 서버',
}

function errorText(e: unknown): string {
  return e instanceof ApiError ? e.message : '데몬에 연결할 수 없습니다'
}

/** 회원 관리·공유 키 모달(F21 5장). admin 전용이고 여는 순간 step-up을 거침. 값은 admin에게도 보이지 않음. */
export function AdminModal({ user }: { readonly user: ApiUser }) {
  const [tab, setTab] = useState<Tab>('members')
  const [steppedUpAt, setSteppedUpAt] = useState<number | null>(null)
  return (
    <AppModal
      kind="admin"
      title="👥 회원 관리 · 공유 키"
      subtitle="admin · 모든 변경은 감사 로그에 기록됩니다"
    >
      <StepUpGate
        reason="회원 관리를 열려면"
        steppedUpAt={steppedUpAt}
        onSteppedUp={setSteppedUpAt}
      >
        <div className="modal-columns">
          <VerticalTabs tabs={TABS} active={tab} onSelect={setTab} />
          <div className="modal-content">
            {tab === 'members' && (
              <MembersTab me={user} onStepUpExpired={() => setSteppedUpAt(null)} />
            )}
            {tab === 'keys' && <SharedKeysTab onStepUpExpired={() => setSteppedUpAt(null)} />}
          </div>
        </div>
      </StepUpGate>
    </AppModal>
  )
}

type Confirm =
  | { kind: 'suspend' | 'resume' | 'deleteToss' | 'transfer'; member: ApiUser }
  | { kind: 'issueCode' }

const CONFIRM_TEXT: Record<Confirm['kind'], (name: string) => string> = {
  suspend: (name) => `${name}을(를) 정지합니다. 로그인할 수 없고 자동화가 즉시 멈춥니다.`,
  resume: (name) => `${name}의 정지를 해제합니다.`,
  deleteToss: (name) =>
    `${name}의 토스 키를 Keychain에서 지웁니다. 다음 로그인 때 다시 입력해야 하고 자동화가 멈춥니다.`,
  transfer: (name) => `admin 역할을 ${name}에게 넘깁니다. 나는 구성원이 되고 이 모달은 닫힙니다.`,
  issueCode: () => '등록 코드를 발급합니다. 코드는 한 번만 보이고 24시간 안에 1회 쓸 수 있습니다.',
}

function MembersTab({
  me,
  onStepUpExpired,
}: {
  readonly me: ApiUser
  readonly onStepUpExpired: () => void
}) {
  const queryClient = useQueryClient()
  const members = useQuery({
    queryKey: MEMBERS_QUERY_KEY,
    queryFn: () => adminApi(localClient).members(),
    retry: false,
  })
  const [confirm, setConfirm] = useState<Confirm | null>(null)
  const [issuedCode, setIssuedCode] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState<{ text: string; isError: boolean } | null>(null)
  const list = members.data ?? []
  const seatsLeft = MAX_MEMBERS - list.length

  async function run(action: Confirm) {
    setBusy(true)
    setMessage(null)
    try {
      const api = adminApi(localClient)
      if (action.kind === 'issueCode') setIssuedCode((await api.issueRegistrationCode()).code)
      else if (action.kind === 'suspend') await api.suspend(action.member.userId)
      else if (action.kind === 'resume') await api.resume(action.member.userId)
      else if (action.kind === 'deleteToss') await api.deleteToss(action.member.userId)
      else {
        await api.transferAdmin(action.member.userId)
        await finishTransfer()
        return
      }
      setConfirm(null)
      void queryClient.invalidateQueries({ queryKey: MEMBERS_QUERY_KEY })
      if (action.kind !== 'issueCode') setMessage({ text: '처리했습니다', isError: false })
    } catch (e) {
      if (isStepUpRequired(e)) onStepUpExpired()
      setMessage({ text: errorText(e), isError: true })
    } finally {
      setBusy(false)
    }
  }

  // 이관하면 나는 일반 구성원이 되므로 admin 화면·캐시를 접고 세션의 역할을 바꿈(요청 때의 세대일 때만)
  async function finishTransfer() {
    const generation = useSessionStore.getState().generation
    const profile = await accountApi(localClient)
      .me()
      .catch(() => null)
    queryClient.removeQueries({ queryKey: ['admin'] })
    if (profile !== null) {
      useSessionStore.getState().applyIfCurrent(generation, profile)
      queryClient.setQueryData(ME_QUERY_KEY, profile)
    }
    useAppModalsStore.getState().close()
  }

  if (members.isError) return <p className="error">회원 목록을 불러오지 못했습니다</p>
  return (
    <div className="step">
      <table className="order-table" aria-label="회원">
        <thead>
          <tr>
            <th>이름</th>
            <th>역할</th>
            <th>상태</th>
            <th>TOTP</th>
            <th>토스 키</th>
            <th></th>
          </tr>
        </thead>
        <tbody>
          {list.map((member) => {
            const isMe = member.userId === me.userId
            return (
              <tr key={member.userId} data-user-id={member.userId}>
                <td>
                  <b>{member.displayName}</b>
                  {isMe && <span className="chip">나</span>}
                </td>
                <td>{member.role === 'ADMIN' ? 'admin' : '구성원'}</td>
                <td>
                  <span className="chip">{member.status === 'ACTIVE' ? '활성' : '정지'}</span>
                </td>
                <td>{member.isTotpEnrolled ? '등록' : '미등록'}</td>
                <td>{member.tossKeyDecision === 'REGISTERED' ? '등록' : '미등록'}</td>
                <td className="row-actions">
                  {member.status === 'ACTIVE' ? (
                    <button
                      type="button"
                      disabled={isMe || busy}
                      onClick={() => setConfirm({ kind: 'suspend', member })}
                    >
                      정지
                    </button>
                  ) : (
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => setConfirm({ kind: 'resume', member })}
                    >
                      해제
                    </button>
                  )}
                  <button
                    type="button"
                    disabled={busy || member.tossKeyDecision !== 'REGISTERED'}
                    onClick={() => setConfirm({ kind: 'deleteToss', member })}
                  >
                    토스 키 삭제
                  </button>
                  <button
                    type="button"
                    disabled={isMe || busy || member.status !== 'ACTIVE'}
                    onClick={() => setConfirm({ kind: 'transfer', member })}
                  >
                    admin 이관
                  </button>
                </td>
              </tr>
            )
          })}
        </tbody>
      </table>
      <p className="small">
        남은 자리 {seatsLeft}/{MAX_MEMBERS - 1} · 디바이스 폐기·데이터 파기는 relay 단계에서 엽니다
      </p>
      {issuedCode !== null ? (
        <div className="confirm-box" role="status" aria-label="등록 코드">
          <p>
            등록 코드 <code className="manual-key">{issuedCode}</code>
          </p>
          <p className="small warn">
            지금만 보입니다. 구성원에게 전달하면 24시간 안에 한 번 쓸 수 있습니다.
          </p>
          <div className="actions">
            <button type="button" onClick={() => void navigator.clipboard?.writeText(issuedCode)}>
              복사
            </button>
            <button type="button" onClick={() => setIssuedCode(null)}>
              닫기
            </button>
          </div>
        </div>
      ) : (
        <button
          type="button"
          disabled={busy || seatsLeft <= 0}
          onClick={() => setConfirm({ kind: 'issueCode' })}
        >
          등록 코드 발급
        </button>
      )}
      {message !== null && (
        <p
          className={message.isError ? 'error' : 'small'}
          role={message.isError ? 'alert' : 'status'}
        >
          {message.text}
        </p>
      )}
      {confirm !== null && (
        <div className="confirm-box" role="alertdialog" aria-label="확인">
          <p>
            {CONFIRM_TEXT[confirm.kind](
              confirm.kind === 'issueCode' ? '' : confirm.member.displayName,
            )}
          </p>
          <div className="actions">
            <button
              type="button"
              className="primary"
              disabled={busy}
              onClick={() => void run(confirm)}
            >
              실행
            </button>
            <button type="button" disabled={busy} onClick={() => setConfirm(null)}>
              돌아가기
            </button>
          </div>
        </div>
      )}
    </div>
  )
}

function SharedKeysTab({ onStepUpExpired }: { readonly onStepUpExpired: () => void }) {
  const queryClient = useQueryClient()
  const catalog = useQuery({
    queryKey: CATALOG_QUERY_KEY,
    queryFn: () => adminApi(localClient).catalog(),
    staleTime: Infinity,
    retry: false,
  })
  const credentials = useQuery({
    queryKey: CREDENTIALS_QUERY_KEY,
    queryFn: () => adminApi(localClient).credentials(),
    retry: false,
  })
  const [busyKind, setBusyKind] = useState<string | null>(null)
  const [message, setMessage] = useState<{ text: string; isError: boolean } | null>(null)
  const [deleting, setDeleting] = useState<ApiCredentialKind | null>(null)
  const refresh = () => queryClient.invalidateQueries({ queryKey: CREDENTIALS_QUERY_KEY })

  async function recheck(kind: string) {
    setBusyKind(kind)
    setMessage(null)
    try {
      const check = await adminApi(localClient).recheckCredential(kind)
      setMessage({
        text:
          check.result === 'OK'
            ? `${kind} 검증에 성공했습니다`
            : `${kind}: ${check.reason ?? check.result}`,
        isError: check.result !== 'OK',
      })
      void refresh()
    } catch (e) {
      if (isStepUpRequired(e)) onStepUpExpired()
      setMessage({ text: errorText(e), isError: true })
    } finally {
      setBusyKind(null)
    }
  }
  async function remove(kind: ApiCredentialKind) {
    setBusyKind(kind.kind)
    setMessage(null)
    try {
      await adminApi(localClient).deleteCredential(kind.kind)
      setDeleting(null)
      setMessage({
        text: `${kind.kind} 키를 지웠습니다. 이 키를 쓰는 기능은 꺼집니다`,
        isError: false,
      })
      void refresh()
    } catch (e) {
      if (isStepUpRequired(e)) onStepUpExpired()
      setMessage({ text: errorText(e), isError: true })
    } finally {
      setBusyKind(null)
    }
  }

  if (catalog.isError || credentials.isError)
    return <p className="error">공유 키 목록을 불러오지 못했습니다</p>
  const shared = (catalog.data ?? []).filter((k) => k.scope === 'SHARED')
  const groups = [...new Set(shared.map((k) => k.group))]
  return (
    <div className="step">
      <p className="lead small">
        새 값을 넣고 "검증"을 누르면 교체됩니다. 성공한 값만 저장되고 실패하면 옛 값이 남습니다.
        값은 admin에게도 끝 4자리만 보입니다.
      </p>
      {groups.map((group) => (
        <section key={group} className="key-group">
          <h3>{GROUP_LABELS[group] ?? group}</h3>
          {shared
            .filter((k) => k.group === group)
            .map((kind) => {
              const meta = credentials.data?.find((c) => c.kind === kind.kind)
              return (
                <div key={kind.kind} className="key-with-actions">
                  <CredentialRow
                    kind={kind}
                    meta={meta}
                    verify={(fields) =>
                      adminApi(localClient)
                        .replaceCredential(kind.kind, fields)
                        .catch((e: unknown) => {
                          if (isStepUpRequired(e)) onStepUpExpired()
                          throw e
                        })
                    }
                    onVerified={() => {
                      // 교체에 성공했으면 앞서 남은 재검증 실패 문구를 지움
                      setMessage(null)
                      void refresh()
                    }}
                  />
                  <div className="row-actions">
                    <button
                      type="button"
                      disabled={
                        busyKind !== null || meta === undefined || meta.status === 'UNREGISTERED'
                      }
                      onClick={() => void recheck(kind.kind)}
                    >
                      재검증
                    </button>
                    <button
                      type="button"
                      disabled={
                        busyKind !== null || meta === undefined || meta.status === 'UNREGISTERED'
                      }
                      onClick={() => setDeleting(kind)}
                    >
                      삭제
                    </button>
                  </div>
                </div>
              )
            })}
        </section>
      ))}
      <p className="small">공유 설정(캐시 서버·SEC 연락처·예산)은 다음 조각에서 엽니다.</p>
      {message !== null && (
        <p
          className={message.isError ? 'error' : 'small'}
          role={message.isError ? 'alert' : 'status'}
        >
          {message.text}
        </p>
      )}
      {deleting !== null && (
        <div className="confirm-box" role="alertdialog" aria-label="키 삭제 확인">
          <p>{deleting.kind} 키를 지웁니다. 이 키를 쓰는 기능은 즉시 꺼집니다.</p>
          <div className="actions">
            <button
              type="button"
              className="primary"
              disabled={busyKind !== null}
              onClick={() => void remove(deleting)}
            >
              삭제
            </button>
            <button type="button" disabled={busyKind !== null} onClick={() => setDeleting(null)}>
              돌아가기
            </button>
          </div>
        </div>
      )}
    </div>
  )
}
