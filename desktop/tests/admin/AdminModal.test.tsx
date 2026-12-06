import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import type { ApiRequest } from '../../src/preload/bridge'
import type { ApiUser } from '@renderer/generated/api-user'
import { useAppModalsStore } from '@renderer/data/store/appModals'
import { useSessionStore } from '@renderer/data/store/session'
import { AdminModal } from '@renderer/features/admin/AdminModal'
import { installBridge, ok, status } from '../support/bridge'

const walter: ApiUser = {
  userId: 'u_1',
  displayName: '월터',
  role: 'ADMIN',
  status: 'ACTIVE',
  isTotpEnrolled: true,
  tossKeyDecision: 'REGISTERED',
}
const jimin: ApiUser = {
  userId: 'u_2',
  displayName: '지민',
  role: 'MEMBER',
  status: 'ACTIVE',
  isTotpEnrolled: true,
  tossKeyDecision: 'LATER',
}

describe('AdminModal', () => {
  const requests: ApiRequest[] = []
  let members: ApiUser[]
  let isTransferred = false
  let isStepUpExpired = false

  beforeEach(() => {
    requests.length = 0
    members = [walter, jimin]
    isTransferred = false
    isStepUpExpired = false
    useAppModalsStore.getState().reset()
    useAppModalsStore.getState().open('admin')
    useSessionStore.getState().signOut()
    useSessionStore.getState().signIn(walter)
    installBridge((request) => {
      requests.push(request)
      if (request.path === '/session/step-up')
        return (request.body as { totpCode: string }).totpCode === '123456'
          ? ok({ lastStepUpAt: '2026-10-13T00:00:00Z' })
          : status(401, { code: 'TotpRejectedException', message: '코드가 맞지 않음' })
      if (request.path === '/me')
        return ok({
          ...walter,
          role: isTransferred ? 'MEMBER' : 'ADMIN',
          lockedUntil: null,
          createdAt: '2026-09-27T00:00:00Z',
          email: null,
          slackUserId: null,
          autoStopOnLogout: false,
        })
      if (request.path === '/admin/members' && request.method === 'GET') return ok(members)
      if (request.path === '/admin/members/registration-codes') return ok({ code: 'REG-CODE-1' })
      if (request.path === '/admin/members/u_2/suspend') {
        members = members.map((m) => (m.userId === 'u_2' ? { ...m, status: 'SUSPENDED' } : m))
        return ok(null)
      }
      if (request.path === '/admin/members/transfer-admin') {
        isTransferred = true
        return ok(null)
      }
      if (request.path === '/admin/credential-kinds')
        return ok([
          {
            kind: 'DART',
            group: 'DISCLOSURE',
            scope: 'SHARED',
            required: true,
            fields: ['VALUE'],
            isSecret: true,
            isLlm: false,
          },
          {
            kind: 'TOSS',
            group: 'BROKER',
            scope: 'USER',
            required: true,
            fields: ['CLIENT_ID', 'CLIENT_SECRET'],
            isSecret: true,
            isLlm: false,
          },
        ])
      if (request.path === '/admin/credentials')
        return ok([
          {
            kind: 'DART',
            group: 'DISCLOSURE',
            scope: 'SHARED',
            required: true,
            fields: ['VALUE'],
            status: 'VERIFIED',
            last4: '1234',
            verifiedAt: '2026-10-13T00:00:00Z',
            statusDetail: null,
            detail: {},
          },
        ])
      if (request.path === '/admin/credentials/DART/recheck')
        return isStepUpExpired
          ? status(403, { code: 'ForbiddenException', message: 'step-up 인증이 필요함' })
          : ok({ result: 'OK', reason: null, detail: {} })
      return status(404)
    })
  })

  function renderModal() {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return render(
      <QueryClientProvider client={client}>
        <AdminModal user={walter} />
      </QueryClientProvider>,
    )
  }

  function passStepUp() {
    fireEvent.change(screen.getByLabelText('TOTP 6자리'), { target: { value: '123456' } })
    fireEvent.click(screen.getByRole('button', { name: '확인' }))
  }

  it('여는 순간 step-up 을 거치고, 틀린 코드는 오류, 맞으면 회원 표가 보임', async () => {
    renderModal()
    expect(screen.queryByRole('table')).toBeNull()
    fireEvent.change(screen.getByLabelText('TOTP 6자리'), { target: { value: '000000' } })
    fireEvent.click(screen.getByRole('button', { name: '확인' }))
    expect((await screen.findByRole('alert')).textContent).toContain('코드가 맞지 않음')

    passStepUp()
    await screen.findByText('지민')
    const table = screen.getByRole('table', { name: '회원' })
    expect(table.textContent).toContain('나')
    // 나 자신은 정지·이관 불가
    const myRow = table.querySelector('[data-user-id="u_1"]') as HTMLElement
    expect((myRow.querySelector('button') as HTMLButtonElement).disabled).toBe(true)
  })

  it('정지는 확인 창을 거쳐 보내고 표를 다시 받으며, 등록 코드는 발급 뒤 한 번만 보임', async () => {
    renderModal()
    passStepUp()
    await screen.findByText('지민')
    const table = screen.getByRole('table', { name: '회원' })
    const jiminRow = table.querySelector('[data-user-id="u_2"]') as HTMLElement
    fireEvent.click(jiminRow.querySelector('button') as HTMLElement)
    expect(screen.getByRole('alertdialog', { name: '확인' }).textContent).toContain(
      '지민을(를) 정지',
    )
    fireEvent.click(screen.getByRole('button', { name: '실행' }))
    await waitFor(() =>
      expect(requests.some((r) => r.path === '/admin/members/u_2/suspend')).toBe(true),
    )
    await waitFor(() =>
      expect(screen.getByRole('table', { name: '회원' }).textContent).toContain('정지'),
    )

    fireEvent.click(screen.getByRole('button', { name: '등록 코드 발급' }))
    fireEvent.click(screen.getByRole('button', { name: '실행' }))
    expect((await screen.findByLabelText('등록 코드')).textContent).toContain('REG-CODE-1')
  })

  it('admin 이관이 끝나면 세션의 역할이 바뀌고 모달이 닫힘', async () => {
    renderModal()
    passStepUp()
    await screen.findByText('지민')
    const jiminRow = screen
      .getByRole('table', { name: '회원' })
      .querySelector('[data-user-id="u_2"]') as HTMLElement
    fireEvent.click(jiminRow.querySelectorAll('button')[2] as HTMLElement)
    expect(screen.getByRole('alertdialog', { name: '확인' }).textContent).toContain(
      'admin 역할을 지민에게',
    )
    fireEvent.click(screen.getByRole('button', { name: '실행' }))
    await waitFor(() => expect(useAppModalsStore.getState().active).toBeNull())
    expect(useSessionStore.getState().user?.role).toBe('MEMBER')
  })

  it('공유 키 탭은 공유 키만 보이고 재검증을 보낼 수 있으며, step-up 만료로 거부되면 TOTP 입력으로 돌아감', async () => {
    renderModal()
    passStepUp()
    fireEvent.click(await screen.findByRole('tab', { name: '공유 키' }))
    expect(await screen.findByText('DART 인증키')).toBeDefined()
    expect(screen.queryByText('토스증권 Open API')).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: '재검증' }))
    expect((await screen.findByRole('status')).textContent).toContain('DART 검증에 성공했습니다')

    isStepUpExpired = true
    fireEvent.click(screen.getByRole('button', { name: '재검증' }))
    expect(await screen.findByLabelText('TOTP 6자리')).toBeDefined()
  })
})
