import type { StreamServerMessage } from '../renderer/generated/stream-server-message'

/** macOS 알림 한 건에 적을 내용. */
export interface SystemNotice {
  readonly title: string
  readonly body: string
}

/**
 * 받은 묶음에서 macOS 알림으로 띄울 것을 고름.
 * 데몬이 띄우라고 표시한 알림만, 앱 창이 앞에 있지 않을 때만 띄움(창을 보고 있으면 토스트로 충분함).
 */
export function systemNoticesOf(
  messages: readonly StreamServerMessage[],
  isWindowFocused: boolean,
): SystemNotice[] {
  if (isWindowFocused) return []
  return messages.flatMap((message) => {
    const arrival = message.type === 'notification' ? message.notification : undefined
    if (arrival === undefined || !arrival.showsSystem) return []
    return [{ title: arrival.item.title, body: arrival.item.body ?? '' }]
  })
}
