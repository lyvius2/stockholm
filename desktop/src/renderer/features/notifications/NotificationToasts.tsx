import { useEffect } from 'react'
import type { ApiNotification } from '@renderer/generated/api-notifications'
import { useNotificationsStore } from '@renderer/data/store/notifications'
import { openNotification } from './openNotification'

/** 토스트가 떠 있는 시간. */
export const NOTICE_TOAST_MS = 6000

/**
 * 새 알림을 화면 오른쪽 아래에 잠깐 띄움.
 * 누르면 알림이 가리키는 곳을 열고, 닫기를 누르거나 시간이 지나면 내려감(알림 센터에는 남음).
 */
export function NotificationToasts() {
  const toasts = useNotificationsStore((s) => s.toasts)
  if (toasts.length === 0) return null
  return (
    <div className="notice-toasts" aria-label="새 알림">
      {toasts.map((toast) => (
        <NoticeToast key={toast.id} notification={toast} />
      ))}
    </div>
  )
}

function NoticeToast({ notification }: { readonly notification: ApiNotification }) {
  const dismiss = useNotificationsStore((s) => s.dismissToast)
  useEffect(() => {
    const timer = window.setTimeout(() => dismiss(notification.id), NOTICE_TOAST_MS)
    return () => window.clearTimeout(timer)
  }, [dismiss, notification.id])
  return (
    <div className="notice-toast" role="status">
      <button type="button" className="notice-item" onClick={() => openNotification(notification)}>
        <span className="notice-title">{notification.title}</span>
        {notification.body !== null && <span className="notice-body">{notification.body}</span>}
      </button>
      <button
        type="button"
        className="link"
        aria-label="알림 닫기"
        onClick={() => dismiss(notification.id)}
      >
        ✕
      </button>
    </div>
  )
}
