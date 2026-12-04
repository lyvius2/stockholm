import type { ApiNotifications } from '@renderer/generated/api-notifications'
import type { Client } from '../client/Client'

/** 알림 센터. 세션 사용자 본인의 알림만 오감. */
export function notificationsApi(client: Client) {
  return {
    inbox: () => client.request<ApiNotifications>('GET', '/notifications'),
    /** 고른 알림을 읽음으로 표시함. 빈 목록이면 본인의 알림 전부. 고친 뒤의 목록을 돌려줌. */
    markRead: (ids: readonly string[]) =>
      client.request<ApiNotifications>('POST', '/notifications/read', { ids }),
  }
}
