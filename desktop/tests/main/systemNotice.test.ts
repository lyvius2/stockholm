import type { StreamServerMessage } from '../../src/renderer/generated/stream-server-message'
import { systemNoticesOf } from '../../src/main/systemNotice'

function notification(title: string, showsSystem: boolean, body: string | null = '본문') {
  return {
    type: 'notification',
    notification: {
      item: {
        id: `n_${title}`,
        kind: 'DISCLOSURE',
        title,
        body,
        link: null,
        createdAt: '2026-12-04T03:00:00Z',
        isRead: false,
      },
      isRecorded: true,
      showsToast: true,
      showsSystem,
    },
  } satisfies StreamServerMessage
}

describe('macOS 알림으로 띄울 것 고르기', () => {
  const messages: StreamServerMessage[] = [
    { type: 'feedState', feedState: { isLive: true, unavailableSymbols: [] } },
    notification('악재 공시 · 삼성전자', true),
    notification('데이터 갱신', false),
    notification('본문 없는 알림', true, null),
  ]

  it('창이 앞에 없을 때 데몬이 띄우라고 한 알림만 고르고, 본문이 없으면 빈 문자열로 둠', () => {
    expect(systemNoticesOf(messages, false)).toEqual([
      { title: '악재 공시 · 삼성전자', body: '본문' },
      { title: '본문 없는 알림', body: '' },
    ])
  })

  it('창을 보고 있으면 아무것도 띄우지 않음', () => {
    expect(systemNoticesOf(messages, true)).toEqual([])
  })
})
