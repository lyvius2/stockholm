import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import type {
  ApiNotificationPreferences,
  ChannelElement,
  UrgentElement,
} from '@renderer/generated/api-notification-preferences'
import type { ApiUser } from '@renderer/generated/api-user'
import { accountApi } from '@renderer/data/api/account'
import { ApiError } from '@renderer/data/client/Client'
import { localClient } from '@renderer/data/client/LocalClient'
import { AppModal } from '@renderer/layout/AppModal'
import { ME_QUERY_KEY } from './ProfileModal'

type Kind = UrgentElement
type Channel = ChannelElement

/** 설계 표의 행. 앱 안 고정·긴급 고정은 데몬도 되돌리지만 화면에서도 잠금. */
const KINDS: ReadonlyArray<{
  id: Kind
  label: string
  isAppFixed: boolean
  isUrgentFixed: boolean
  isAdminOnly: boolean
}> = [
  { id: 'FILL', label: '체결·거부', isAppFixed: true, isUrgentFixed: false, isAdminOnly: false },
  {
    id: 'GUARDRAIL',
    label: '가드레일 발동·자동 주문 거부',
    isAppFixed: true,
    isUrgentFixed: false,
    isAdminOnly: false,
  },
  {
    id: 'APPROVAL',
    label: '승인 요청',
    isAppFixed: true,
    isUrgentFixed: false,
    isAdminOnly: false,
  },
  {
    id: 'KILL_SWITCH',
    label: '킬 스위치·자동화 정지',
    isAppFixed: true,
    isUrgentFixed: true,
    isAdminOnly: false,
  },
  {
    id: 'DEBATE_DONE',
    label: '토론 완료',
    isAppFixed: false,
    isUrgentFixed: false,
    isAdminOnly: false,
  },
  {
    id: 'DATA_UPDATE',
    label: '데이터 갱신(연기금)',
    isAppFixed: false,
    isUrgentFixed: false,
    isAdminOnly: false,
  },
  {
    id: 'DISCLOSURE',
    label: '보유·관심 종목 공시',
    isAppFixed: false,
    isUrgentFixed: false,
    isAdminOnly: false,
  },
  {
    id: 'REPORT',
    label: '일간·주간 리포트',
    isAppFixed: false,
    isUrgentFixed: false,
    isAdminOnly: false,
  },
  {
    id: 'KEY_ISSUE',
    label: '키 만료·검증 실패·IP 변경',
    isAppFixed: false,
    isUrgentFixed: false,
    isAdminOnly: false,
  },
  {
    id: 'LLM_BUDGET',
    label: 'LLM 예산 80%·초과',
    isAppFixed: false,
    isUrgentFixed: false,
    isAdminOnly: true,
  },
]
const CHANNELS: ReadonlyArray<{ id: Channel; label: string }> = [
  { id: 'APP', label: '앱 안' },
  { id: 'MACOS', label: 'macOS' },
  { id: 'SLACK', label: 'Slack DM' },
]

export const NOTIFICATIONS_QUERY_KEY = ['me', 'notifications'] as const

/** 알림 설정 모달(F21 4장). 채널×항목 표, 야간 방해 금지, Slack 수량·금액 포함. 저장 버튼으로 한 번에 저장함. */
export function NotificationsModal({ user }: { readonly user: ApiUser }) {
  const profile = useQuery({
    queryKey: ME_QUERY_KEY,
    queryFn: () => accountApi(localClient).me(),
    retry: false,
  })
  const loaded = useQuery({
    queryKey: NOTIFICATIONS_QUERY_KEY,
    queryFn: () => accountApi(localClient).notifications(),
    retry: false,
  })
  return (
    <AppModal kind="notifications" title={`🔔 알림 설정 · ${user.displayName}`}>
      {loaded.isError ? (
        <p className="error">알림 설정을 불러오지 못했습니다</p>
      ) : loaded.data === undefined ? (
        <p className="placeholder">불러오는 중…</p>
      ) : (
        <NotificationsForm
          key={loaded.dataUpdatedAt}
          initial={loaded.data}
          isAdmin={user.role === 'ADMIN'}
          hasSlackAccount={
            profile.data?.slackUserId !== null && profile.data?.slackUserId !== undefined
          }
        />
      )}
    </AppModal>
  )
}

function NotificationsForm({
  initial,
  isAdmin,
  hasSlackAccount,
}: {
  readonly initial: ApiNotificationPreferences
  readonly isAdmin: boolean
  readonly hasSlackAccount: boolean
}) {
  const queryClient = useQueryClient()
  const [draft, setDraft] = useState<ApiNotificationPreferences>(initial)
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState<{ text: string; isError: boolean } | null>(null)
  // 저장 버튼은 바뀐 것이 있을 때만 활성화함. 파생값이므로 state로 관리하지 않음
  const isDirty = JSON.stringify(draft) !== JSON.stringify(initial)

  function hasChannel(kind: Kind, channel: Channel): boolean {
    return (draft.channels[kind] ?? []).includes(channel)
  }
  function toggleChannel(kind: Kind, channel: Channel) {
    const current = draft.channels[kind] ?? []
    const next = current.includes(channel)
      ? current.filter((c) => c !== channel)
      : [...current, channel]
    setDraft({ ...draft, channels: { ...draft.channels, [kind]: next } })
  }
  function toggleUrgent(kind: Kind) {
    const next = draft.urgent.includes(kind)
      ? draft.urgent.filter((k) => k !== kind)
      : [...draft.urgent, kind]
    setDraft({ ...draft, urgent: next })
  }
  async function save() {
    setBusy(true)
    setMessage(null)
    try {
      const saved = await accountApi(localClient).saveNotifications(draft)
      setDraft(saved)
      // 저장값이 새 기준이 되도록 캐시도 갱신함(되돌리기는 마지막 저장값으로, 다시 열어도 같은 값)
      queryClient.setQueryData(NOTIFICATIONS_QUERY_KEY, saved)
      setMessage({ text: '저장했습니다', isError: false })
    } catch (e) {
      setMessage({
        text: e instanceof ApiError ? e.message : '데몬에 연결할 수 없습니다',
        isError: true,
      })
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="step">
      <p className="lead small">
        앱 안 알림(토스트 + 알림 센터)은 항상 켜져 있고, macOS 알림은 창이 닫혀 트레이만 있을 때
        옵니다. Slack DM은 내 수신 계정과 admin의 봇 토큰이 모두 있어야 보냅니다
        {hasSlackAccount ? '' : '(회원정보에서 Slack 수신 계정을 먼저 등록하세요)'}.
      </p>
      <table className="notify-table" aria-label="알림 항목">
        <thead>
          <tr>
            <th>알림</th>
            {CHANNELS.map((c) => (
              <th key={c.id}>{c.label}</th>
            ))}
            <th title="야간 방해 금지 중에도 알립니다">긴급</th>
          </tr>
        </thead>
        <tbody>
          {KINDS.filter((k) => isAdmin || !k.isAdminOnly).map((kind) => (
            <tr key={kind.id}>
              <td>{kind.label}</td>
              {CHANNELS.map((channel) => {
                const isFixed = channel.id === 'APP' && kind.isAppFixed
                return (
                  <td key={channel.id}>
                    <input
                      type="checkbox"
                      aria-label={`${kind.label} ${channel.label}`}
                      checked={isFixed || hasChannel(kind.id, channel.id)}
                      disabled={isFixed || busy}
                      title={isFixed ? '끌 수 없습니다' : undefined}
                      onChange={() => toggleChannel(kind.id, channel.id)}
                    />
                  </td>
                )
              })}
              <td>
                <input
                  type="checkbox"
                  aria-label={`${kind.label} 긴급`}
                  checked={kind.isUrgentFixed || draft.urgent.includes(kind.id)}
                  disabled={kind.isUrgentFixed || busy}
                  title={kind.isUrgentFixed ? '끌 수 없습니다' : undefined}
                  onChange={() => toggleUrgent(kind.id)}
                />
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      <section className="subsection">
        <h3>야간 방해 금지</h3>
        <label className="toggle-row">
          <input
            type="checkbox"
            checked={draft.quietHours.isEnabled}
            disabled={busy}
            onChange={(e) =>
              setDraft({
                ...draft,
                quietHours: { ...draft.quietHours, isEnabled: e.target.checked },
              })
            }
          />
          <span>
            <b>켜기</b>
            <span className="small">
              켜져 있으면 "긴급" 알림만 통과합니다. 미국 장 시간과 겹칠 수 있으니 주의하세요
            </span>
          </span>
        </label>
        <div className="actions">
          <label className="field">
            <span className="field-label">시작(KST)</span>
            <input
              type="time"
              aria-label="방해 금지 시작"
              value={draft.quietHours.from}
              disabled={busy}
              onChange={(e) =>
                setDraft({ ...draft, quietHours: { ...draft.quietHours, from: e.target.value } })
              }
            />
          </label>
          <label className="field">
            <span className="field-label">끝(KST)</span>
            <input
              type="time"
              aria-label="방해 금지 끝"
              value={draft.quietHours.to}
              disabled={busy}
              onChange={(e) =>
                setDraft({ ...draft, quietHours: { ...draft.quietHours, to: e.target.value } })
              }
            />
          </label>
        </div>
      </section>
      <section className="subsection">
        <h3>Slack 내용 수준</h3>
        <label className="toggle-row">
          <input
            type="checkbox"
            checked={draft.slackIncludesAmounts}
            disabled={busy}
            onChange={(e) => setDraft({ ...draft, slackIncludesAmounts: e.target.checked })}
          />
          <span>
            <b>수량·금액 포함</b>
            <span className="small">
              끄면 종목·방향·건수만 보냅니다(기본). relay를 붙여도 서버가 읽을 수 있는 최소 정보만
              나갑니다
            </span>
          </span>
        </label>
      </section>
      <p className="small">
        테스트 알림은 알림 발송(6단계)이 생기면 세 채널로 한 통씩 보낼 수 있습니다.
      </p>
      {message !== null && (
        <p
          className={message.isError ? 'error' : 'small'}
          role={message.isError ? 'alert' : 'status'}
        >
          {message.text}
        </p>
      )}
      <div className="actions">
        <button
          type="button"
          className="primary"
          disabled={busy || !isDirty}
          onClick={() => void save()}
        >
          저장
        </button>
        <button type="button" disabled={busy || !isDirty} onClick={() => setDraft(initial)}>
          되돌리기
        </button>
      </div>
    </div>
  )
}
