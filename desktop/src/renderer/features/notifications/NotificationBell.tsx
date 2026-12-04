import { useEffect, useState } from 'react'
import type { ApiNotification } from '@renderer/generated/api-notifications'
import { useNotificationsStore } from '@renderer/data/store/notifications'
import { shortDateTimeLabel } from '@renderer/shared/format/instant'
import { openNotification } from './openNotification'

/** 배지에 적는 가장 큰 수. 넘으면 99+로 적음. */
const BADGE_MAX = 99

/**
 * 상단 바의 알림 버튼과 알림 목록(알림 센터).
 * 읽지 않은 알림 수를 배지로 보이고, 누르면 최근 알림이 아래로 펼쳐짐.
 * 알림을 누르면 읽음으로 표시하고 그 알림이 가리키는 곳을 엶.
 */
export function NotificationBell() {
  const [isOpen, setOpen] = useState(false)
  const items = useNotificationsStore((s) => s.items)
  const unreadCount = useNotificationsStore((s) => s.unreadCount)
  const load = useNotificationsStore((s) => s.load)
  const markRead = useNotificationsStore((s) => s.markRead)
  const [hasFailed, setFailed] = useState(false)

  // 로그인 직후 한 번, 목록을 열 때마다 다시 받아 다른 창·재시작 사이의 변화를 맞춤
  useEffect(() => {
    load()
      .then(() => setFailed(false))
      .catch(() => setFailed(true))
  }, [load, isOpen])

  useEffect(() => {
    if (!isOpen) return undefined
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setOpen(false)
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [isOpen])

  function open(notification: ApiNotification) {
    setOpen(false)
    openNotification(notification)
  }

  return (
    <div className="notice-bell">
      <button
        type="button"
        aria-haspopup="dialog"
        aria-expanded={isOpen}
        aria-label={unreadCount === 0 ? '알림' : `알림, 읽지 않은 알림 ${unreadCount}건`}
        className={isOpen ? 'active' : undefined}
        onClick={() => setOpen((v) => !v)}
      >
        🔔
        {unreadCount > 0 && (
          <span className="notice-badge" aria-hidden="true">
            {unreadCount > BADGE_MAX ? `${BADGE_MAX}+` : unreadCount}
          </span>
        )}
      </button>
      {isOpen && (
        <section className="notice-list" role="dialog" aria-label="알림">
          <header>
            <b>알림</b>
            <button
              type="button"
              className="link small"
              disabled={unreadCount === 0}
              onClick={() => void markRead([]).catch(() => setFailed(true))}
            >
              모두 읽음
            </button>
          </header>
          {hasFailed && <p className="warn small">알림을 불러오지 못했습니다. 다시 열어 주세요</p>}
          {items.length === 0 && !hasFailed && <p className="placeholder small">알림이 없습니다</p>}
          <ul>
            {items.map((item) => (
              <li key={item.id}>
                <button
                  type="button"
                  className={item.isRead ? 'notice-item' : 'notice-item unread'}
                  onClick={() => open(item)}
                >
                  <span className="notice-title">{item.title}</span>
                  {item.body !== null && <span className="notice-body">{item.body}</span>}
                  <span className="notice-time">{shortDateTimeLabel(item.createdAt)}</span>
                </button>
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  )
}
