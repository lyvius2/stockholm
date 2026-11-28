import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import type { ApiRequest } from '../../src/preload/bridge'
import type { ApiNotificationPreferences } from '@renderer/generated/api-notification-preferences'
import type { ApiUser } from '@renderer/generated/api-user'
import { useAppModalsStore } from '@renderer/data/store/appModals'
import { NotificationsModal } from '@renderer/features/account/NotificationsModal'
import { installBridge, ok, status } from '../support/bridge'

const member: ApiUser = {
  userId: 'u_2',
  displayName: '지민',
  role: 'MEMBER',
  status: 'ACTIVE',
  isTotpEnrolled: true,
  tossKeyDecision: 'REGISTERED',
}

const defaults: ApiNotificationPreferences = {
  channels: {
    FILL: ['APP', 'MACOS', 'SLACK'],
    GUARDRAIL: ['APP', 'MACOS', 'SLACK'],
    APPROVAL: ['APP', 'MACOS', 'SLACK'],
    KILL_SWITCH: ['APP', 'MACOS', 'SLACK'],
    DEBATE_DONE: ['APP', 'MACOS'],
    DATA_UPDATE: ['APP'],
    REPORT: ['APP', 'SLACK'],
    KEY_ISSUE: ['APP', 'MACOS', 'SLACK'],
    LLM_BUDGET: ['APP', 'SLACK'],
  },
  urgent: ['GUARDRAIL', 'APPROVAL', 'KILL_SWITCH', 'KEY_ISSUE'],
  quietHours: { isEnabled: false, from: '23:00', to: '07:00' },
  slackIncludesAmounts: false,
}

describe('NotificationsModal', () => {
  const requests: ApiRequest[] = []

  beforeEach(() => {
    requests.length = 0
    useAppModalsStore.getState().reset()
    useAppModalsStore.getState().open('notifications')
    installBridge((request) => {
      requests.push(request)
      if (request.path === '/me' && request.method === 'GET')
        return ok({
          ...member,
          lockedUntil: null,
          createdAt: '2026-09-27T00:00:00Z',
          email: null,
          slackUserId: 'U0JIMIN',
          autoStopOnLogout: false,
        })
      if (request.path === '/me/notifications' && request.method === 'GET') return ok(defaults)
      if (request.path === '/me/notifications' && request.method === 'PUT') return ok(request.body)
      return status(404)
    })
  })

  it('고정 칸은 잠겨 있고, 구성원에게는 LLM 예산 행이 없으며, 저장하면 전체 설정을 보내고 저장값이 새 기준이 됨', async () => {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(
      <QueryClientProvider client={client}>
        <NotificationsModal user={member} />
      </QueryClientProvider>,
    )
    const fillApp = await screen.findByLabelText('체결·거부 앱 안')
    expect(fillApp).toHaveProperty('disabled', true)
    expect(fillApp).toHaveProperty('checked', true)
    expect(screen.getByLabelText('킬 스위치·자동화 정지 긴급')).toHaveProperty('disabled', true)
    expect(screen.queryByText('LLM 예산 80%·초과')).toBeNull()
    expect(screen.getByRole('button', { name: '저장' })).toHaveProperty('disabled', true)

    fireEvent.click(screen.getByLabelText('토론 완료 Slack DM'))
    fireEvent.click(screen.getByLabelText('체결·거부 긴급'))
    const quietToggle = screen
      .getByLabelText('방해 금지 시작')
      .closest('section')
      ?.querySelector('input[type="checkbox"]') as HTMLElement
    fireEvent.click(quietToggle)
    fireEvent.change(screen.getByLabelText('방해 금지 시작'), { target: { value: '22:30' } })
    fireEvent.click(screen.getByRole('button', { name: '저장' }))

    await waitFor(() => expect(requests.some((r) => r.method === 'PUT')).toBe(true))
    const body = requests.find((r) => r.method === 'PUT')?.body as ApiNotificationPreferences
    expect(body.channels['DEBATE_DONE']).toEqual(['APP', 'MACOS', 'SLACK'])
    expect(body.urgent).toContain('FILL')
    expect(body.quietHours).toEqual({ isEnabled: true, from: '22:30', to: '07:00' })
    expect(await screen.findByRole('status')).toBeDefined()

    // 저장값이 새 기준이 됨: 저장 직후에는 바뀐 것이 없고, 다시 바꾼 뒤 되돌리면 마지막 저장값으로 돌아감
    await waitFor(() =>
      expect(screen.getByRole('button', { name: '저장' })).toHaveProperty('disabled', true),
    )
    fireEvent.click(screen.getByLabelText('토론 완료 Slack DM'))
    expect(screen.getByLabelText('토론 완료 Slack DM')).toHaveProperty('checked', false)
    fireEvent.click(screen.getByRole('button', { name: '되돌리기' }))
    expect(screen.getByLabelText('토론 완료 Slack DM')).toHaveProperty('checked', true)
    expect(screen.getByLabelText('방해 금지 시작')).toHaveProperty('value', '22:30')
  })
})
