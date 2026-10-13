import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import type { ApiRequest } from '../../src/preload/bridge'
import type { ApiProfile } from '@renderer/generated/api-profile'
import type { ApiUser } from '@renderer/generated/api-user'
import { useAppModalsStore } from '@renderer/data/store/appModals'
import { useSessionStore } from '@renderer/data/store/session'
import { ProfileModal } from '@renderer/features/account/ProfileModal'
import { installBridge, ok, status } from '../support/bridge'

const walter: ApiUser = {
  userId: 'u_1',
  displayName: '월터',
  role: 'ADMIN',
  status: 'ACTIVE',
  isTotpEnrolled: true,
  tossKeyDecision: 'REGISTERED',
}
const profile: ApiProfile = {
  ...walter,
  lockedUntil: null,
  createdAt: '2026-09-27T00:00:00Z',
  email: null,
  slackUserId: null,
  autoStopOnLogout: false,
}
const jimin: ApiUser = { ...walter, userId: 'u_2', displayName: '지민', role: 'MEMBER' }

describe('ProfileModal', () => {
  const requests: ApiRequest[] = []
  // 프로필 저장 응답을 붙잡아 두는 문(늦은 응답 재현)
  let holdProfileSave: Promise<void> | null = null

  beforeEach(() => {
    requests.length = 0
    holdProfileSave = null
    useAppModalsStore.getState().reset()
    useAppModalsStore.getState().open('profile')
    useSessionStore.getState().signOut()
    useSessionStore.getState().signIn(walter)
    installBridge(async (request) => {
      requests.push(request)
      if (request.method === 'GET' && request.path === '/me') return ok(profile)
      if (request.method === 'PUT' && request.path === '/me/profile') {
        const body = request.body as Partial<ApiProfile>
        if (body.displayName === '지민')
          return status(400, {
            code: 'InvalidValueException',
            message: '다른 사용자가 쓰는 이름: 지민',
          })
        if (holdProfileSave !== null) await holdProfileSave
        return ok({ ...profile, ...body })
      }
      if (request.method === 'PUT' && request.path === '/me/password') {
        const body = request.body as { currentPassword: string }
        return body.currentPassword === 'wrong'
          ? status(401, {
              code: 'AuthenticationFailedException',
              message: '현재 비밀번호가 맞지 않음',
            })
          : ok(null)
      }
      if (request.method === 'POST' && request.path === '/session/step-up')
        return ok({ lastStepUpAt: '2026-10-13T00:00:00Z' })
      if (request.method === 'POST' && request.path === '/me/recovery-codes')
        return ok({ codes: ['AAAA-1111', 'BBBB-2222'] })
      if (request.path === '/assets/consent')
        return ok({ status: 'NONE', consentedAt: null, expiresAt: null })
      return status(404)
    })
  })

  function renderModal() {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return render(
      <QueryClientProvider client={client}>
        <ProfileModal user={walter} />
      </QueryClientProvider>,
    )
  }

  it('기본 탭은 이름·이메일·Slack 을 저장하고 세션의 사용자를 갱신하며, 이름 중복은 오류로 보임', async () => {
    renderModal()
    fireEvent.change(await screen.findByLabelText('Slack 수신 계정 (선택)'), {
      target: { value: ' U0WALTER ' },
    })
    fireEvent.change(screen.getByLabelText('표시 이름'), { target: { value: '월터W' } })
    fireEvent.click(screen.getByRole('button', { name: '저장' }))
    await screen.findByRole('status')
    const put = requests.find((r) => r.method === 'PUT' && r.path === '/me/profile')
    expect(put?.body).toEqual({
      displayName: '월터W',
      email: null,
      slackUserId: 'U0WALTER',
      autoStopOnLogout: false,
    })
    expect(useSessionStore.getState().user?.displayName).toBe('월터W')

    fireEvent.change(screen.getByLabelText('표시 이름'), { target: { value: '지민' } })
    fireEvent.click(screen.getByRole('button', { name: '저장' }))
    expect((await screen.findByRole('alert')).textContent).toContain('다른 사용자가 쓰는 이름')
  })

  it('저장 중 로그아웃·다른 사용자 로그인이 있으면 늦은 응답으로 세션을 덮지 않음', async () => {
    let release: () => void = () => undefined
    holdProfileSave = new Promise<void>((resolve) => {
      release = resolve
    })
    renderModal()
    fireEvent.change(await screen.findByLabelText('표시 이름'), { target: { value: '월터W' } })
    fireEvent.click(screen.getByRole('button', { name: '저장' }))
    await waitFor(() => expect(requests.some((r) => r.method === 'PUT')).toBe(true))

    act(() => {
      useSessionStore.getState().signOut()
      useSessionStore.getState().signIn(jimin)
    })
    release()
    await act(() => new Promise((resolve) => setTimeout(resolve, 0)))
    expect(useSessionStore.getState().user).toEqual(jimin)
  })

  it('비밀번호 변경은 확인이 맞고 12자 이상일 때만 보내고, 틀린 현재 비밀번호는 오류', async () => {
    renderModal()
    fireEvent.click(await screen.findByRole('tab', { name: '로그인 수단' }))
    const button = screen.getByRole('button', { name: '비밀번호 변경' })
    fireEvent.change(screen.getByLabelText('현재 비밀번호'), { target: { value: 'wrong' } })
    fireEvent.change(screen.getByLabelText('새 비밀번호'), { target: { value: 'short' } })
    fireEvent.change(screen.getByLabelText('새 비밀번호 확인'), { target: { value: 'short' } })
    expect(button).toHaveProperty('disabled', true)

    fireEvent.change(screen.getByLabelText('새 비밀번호'), {
      target: { value: 'new-horse-battery-1' },
    })
    fireEvent.change(screen.getByLabelText('새 비밀번호 확인'), {
      target: { value: 'new-horse-battery-1' },
    })
    expect(button).toHaveProperty('disabled', false)
    fireEvent.click(button)
    expect((await screen.findByRole('alert')).textContent).toContain('현재 비밀번호가 맞지 않음')

    fireEvent.change(screen.getByLabelText('현재 비밀번호'), {
      target: { value: 'correct-horse-battery' },
    })
    fireEvent.click(screen.getByRole('button', { name: '비밀번호 변경' }))
    await waitFor(() =>
      expect(screen.getByRole('status').textContent).toContain('비밀번호를 바꿨습니다'),
    )
    expect(screen.getByLabelText('현재 비밀번호')).toHaveProperty('value', '')
  })

  it('복구 코드 재발급은 step-up 을 거친 뒤 한 번만 보임', async () => {
    renderModal()
    fireEvent.click(await screen.findByRole('tab', { name: '로그인 수단' }))
    fireEvent.click(screen.getByRole('button', { name: '복구 코드 재발급' }))
    fireEvent.change(screen.getByLabelText('TOTP 6자리'), { target: { value: '123456' } })
    fireEvent.click(screen.getByRole('button', { name: '확인' }))
    fireEvent.click(await screen.findByRole('button', { name: '재발급' }))
    expect((await screen.findByLabelText('복구 코드')).textContent).toContain('AAAA-1111')
    expect(requests.filter((r) => r.path === '/session/step-up')).toHaveLength(1)
    expect(requests.filter((r) => r.path === '/me/recovery-codes')).toHaveLength(1)
  })
})
