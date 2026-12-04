import { create } from 'zustand'
import type { ApiNotification, ApiNotifications } from '@renderer/generated/api-notifications'
import type { StreamNotificationArrival } from '@renderer/generated/stream-server-message'
import { notificationsApi } from '../api/notifications'
import { localClient } from '../client/LocalClient'
import type { Client } from '../client/Client'
import { useSessionStore } from './session'

/** 한 번에 화면에 쌓아 두는 토스트 수. 넘치면 오래된 것부터 내림. */
export const MAX_TOASTS = 3

interface NotificationsState {
  readonly items: readonly ApiNotification[]
  readonly unreadCount: number
  /** 화면 오른쪽 아래에 떠 있는 알림. */
  readonly toasts: readonly ApiNotification[]
  /** 데몬에서 본인의 알림 목록을 받음(로그인 직후와 알림 목록을 열 때). */
  load(client?: Client): Promise<void>
  /** 스트림으로 온 새 알림을 목록 맨 위에 넣고, 띄우라고 했으면 토스트로도 올림. */
  arrive(arrival: StreamNotificationArrival): void
  /** 고른 알림을 읽음으로 표시함. 빈 목록이면 전부. 화면은 먼저 고치고 데몬의 답으로 맞춤. */
  markRead(ids: readonly string[], client?: Client): Promise<void>
  dismissToast(id: string): void
  reset(): void
}

const EMPTY = { items: [], unreadCount: 0, toasts: [] }

/**
 * 알림 센터의 화면 상태.
 * 목록의 원본은 데몬이고, 새 알림은 로컬 스트림으로 바로 받아 덧붙임.
 */
export const useNotificationsStore = create<NotificationsState>((set) => ({
  ...EMPTY,
  load: async (client = localClient) => {
    const generation = useSessionStore.getState().generation
    const inbox = await notificationsApi(client).inbox()
    // 받는 사이 사용자가 바뀌었으면 앞 사용자의 알림을 올리지 않음
    if (useSessionStore.getState().generation === generation) set(fromInbox(inbox))
  },
  arrive: ({ item, isRecorded, showsToast }) =>
    set((state) => {
      const isKnown = state.items.some((known) => known.id === item.id)
      const isListed = isRecorded && !isKnown
      return {
        items: isListed ? [item, ...state.items] : state.items,
        unreadCount: isListed ? state.unreadCount + 1 : state.unreadCount,
        toasts: showsToast ? [...state.toasts, item].slice(-MAX_TOASTS) : state.toasts,
      }
    }),
  markRead: async (ids, client = localClient) => {
    const targets = new Set(ids)
    const isTarget = (item: ApiNotification) => targets.size === 0 || targets.has(item.id)
    const generation = useSessionStore.getState().generation
    set((state) => {
      const items = state.items.map((item) =>
        isTarget(item) && !item.isRead ? { ...item, isRead: true } : item,
      )
      return { items, unreadCount: items.filter((item) => !item.isRead).length }
    })
    const inbox = await notificationsApi(client).markRead(ids)
    if (useSessionStore.getState().generation === generation) set(fromInbox(inbox))
  },
  dismissToast: (id) =>
    set((state) => ({ toasts: state.toasts.filter((toast) => toast.id !== id) })),
  reset: () => set(EMPTY),
}))

function fromInbox(inbox: ApiNotifications) {
  return { items: inbox.items, unreadCount: inbox.unreadCount }
}

// 로그인한 사용자가 바뀌면 앞 사용자의 알림과 토스트를 지움
useSessionStore.subscribe((state, previous) => {
  if (state.generation !== previous.generation) useNotificationsStore.getState().reset()
})
