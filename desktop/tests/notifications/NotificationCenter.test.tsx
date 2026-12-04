import { act, fireEvent, render, screen, waitFor } from '@testing-library/react'
import type { ApiRequest } from '../../src/preload/bridge'
import type { ApiNotification } from '@renderer/generated/api-notifications'
import { useAppModalsStore } from '@renderer/data/store/appModals'
import { useDrawersStore } from '@renderer/data/store/drawers'
import { useNotificationsStore } from '@renderer/data/store/notifications'
import { useSessionStore } from '@renderer/data/store/session'
import { useStockInfoViewStore } from '@renderer/data/store/stockInfoView'
import { useStockStore } from '@renderer/data/store/stock'
import { NotificationBell } from '@renderer/features/notifications/NotificationBell'
import {
  NOTICE_TOAST_MS,
  NotificationToasts,
} from '@renderer/features/notifications/NotificationToasts'
import { installBridge, ok, status } from '../support/bridge'

const samsung = { market: 'KR', code: '005930' } as const

function notice(id: string, overrides: Partial<ApiNotification> = {}): ApiNotification {
  return {
    id,
    kind: 'DISCLOSURE',
    title: '악재 공시 · 삼성전자',
    body: '주요사항보고서 (유상증자결정)',
    link: { target: 'STOCK_DISCLOSURES', symbol: samsung },
    createdAt: '2026-12-04T03:00:00Z',
    isRead: false,
    ...overrides,
  }
}

const arrival = (item: ApiNotification, shows: { toast?: boolean; recorded?: boolean } = {}) => ({
  item,
  isRecorded: shows.recorded ?? true,
  showsToast: shows.toast ?? true,
  showsSystem: false,
})

describe('알림 센터', () => {
  let inbox: ApiNotification[]
  const requests: ApiRequest[] = []
  let isFailing: boolean

  beforeEach(() => {
    requests.length = 0
    isFailing = false
    inbox = [
      notice('n_2'),
      notice('n_1', {
        kind: 'DATA_UPDATE',
        title: '국민연금 보유 자료가 새로 나왔습니다',
        body: null,
        link: { target: 'PENSION_HOLDINGS', symbol: null },
        isRead: true,
      }),
    ]
    useNotificationsStore.getState().reset()
    useDrawersStore.getState().reset()
    useAppModalsStore.getState().reset()
    useStockStore.getState().reset()
    useStockInfoViewStore.getState().reset()
    installBridge((request) => {
      requests.push(request)
      if (isFailing) return status(503)
      const unread = () => inbox.filter((item) => !item.isRead).length
      if (request.method === 'GET' && request.path === '/notifications')
        return ok({ items: inbox, unreadCount: unread() })
      if (request.method === 'POST' && request.path === '/notifications/read') {
        const ids = (request.body as { ids: string[] }).ids
        inbox = inbox.map((item) =>
          ids.length === 0 || ids.includes(item.id) ? { ...item, isRead: true } : item,
        )
        return ok({ items: inbox, unreadCount: unread() })
      }
      return status(404)
    })
  })

  it('읽지 않은 수를 배지로 보이고, 누르면 최근 알림이 펼쳐지며 Esc로 닫힘', async () => {
    render(<NotificationBell />)
    const bell = await screen.findByRole('button', { name: '알림, 읽지 않은 알림 1건' })
    expect(bell.textContent).toContain('1')

    fireEvent.click(bell)
    const list = screen.getByRole('dialog', { name: '알림' })
    expect(list.textContent).toContain('악재 공시 · 삼성전자')
    expect(list.textContent).toContain('주요사항보고서 (유상증자결정)')
    expect(list.textContent).toContain('국민연금 보유 자료가 새로 나왔습니다')

    fireEvent.keyDown(window, { key: 'Escape' })
    expect(screen.queryByRole('dialog', { name: '알림' })).toBeNull()
  })

  it('공시 알림을 누르면 읽음으로 표시하고 그 종목의 종목 정보 서랍 공시 탭을 엶', async () => {
    render(<NotificationBell />)
    fireEvent.click(await screen.findByRole('button', { name: '알림, 읽지 않은 알림 1건' }))
    fireEvent.click(screen.getByRole('button', { name: /악재 공시 · 삼성전자/ }))

    expect(useStockStore.getState().current).toEqual(samsung)
    expect(useDrawersStore.getState().open).toContain('stockInfo')
    expect(useStockInfoViewStore.getState().tab).toBe('disclosures')
    expect(screen.queryByRole('dialog', { name: '알림' })).toBeNull()
    await waitFor(() => expect(screen.getByRole('button', { name: '알림' })).toBeDefined())
    expect(requests.find((r) => r.method === 'POST')?.body).toEqual({ ids: ['n_2'] })
  })

  it('연기금 알림을 누르면 연기금종목 모달을 열고, 이미 읽은 알림은 다시 읽음으로 보내지 않음', async () => {
    render(<NotificationBell />)
    fireEvent.click(await screen.findByRole('button', { name: '알림, 읽지 않은 알림 1건' }))
    fireEvent.click(screen.getByRole('button', { name: /국민연금 보유 자료/ }))

    expect(useAppModalsStore.getState().active).toBe('pension')
    expect(requests.some((r) => r.method === 'POST')).toBe(false)
  })

  it('모두 읽음을 누르면 빈 목록을 보내 전부 읽음으로 표시하고 배지가 사라짐', async () => {
    render(<NotificationBell />)
    fireEvent.click(await screen.findByRole('button', { name: '알림, 읽지 않은 알림 1건' }))
    fireEvent.click(screen.getByRole('button', { name: '모두 읽음' }))

    await waitFor(() => expect(useNotificationsStore.getState().unreadCount).toBe(0))
    expect(requests.find((r) => r.method === 'POST')?.body).toEqual({ ids: [] })
    expect((screen.getByRole('button', { name: '모두 읽음' }) as HTMLButtonElement).disabled).toBe(
      true,
    )
  })

  it('알림이 없으면 없다고 알리고, 받지 못하면 다시 열라고 알림', async () => {
    inbox = []
    const first = render(<NotificationBell />)
    fireEvent.click(screen.getByRole('button', { name: '알림' }))
    expect(await screen.findByText('알림이 없습니다')).toBeDefined()
    first.unmount()

    isFailing = true
    render(<NotificationBell />)
    fireEvent.click(screen.getByRole('button', { name: '알림' }))
    expect(await screen.findByText('알림을 불러오지 못했습니다. 다시 열어 주세요')).toBeDefined()
  })

  it('스트림으로 온 새 알림은 목록 맨 위와 배지에 더해지고, 같은 알림이 다시 와도 한 번만 셈', () => {
    const store = useNotificationsStore.getState()
    act(() => {
      store.arrive(arrival(notice('n_3')))
      store.arrive(arrival(notice('n_3')))
      store.arrive(arrival(notice('n_4'), { recorded: false }))
    })

    expect(useNotificationsStore.getState().items.map((item) => item.id)).toEqual(['n_3'])
    expect(useNotificationsStore.getState().unreadCount).toBe(1)
  })

  it('띄우라고 한 알림만 토스트로 뜨고 셋까지만 쌓이며, 시간이 지나면 내려가되 목록에는 남음', () => {
    vi.useFakeTimers()
    render(<NotificationToasts />)
    act(() => {
      const store = useNotificationsStore.getState()
      store.arrive(arrival(notice('n_3'), { toast: false }))
      for (const id of ['n_4', 'n_5', 'n_6', 'n_7'])
        store.arrive(arrival(notice(id, { title: `새 공시 · ${id}` })))
    })

    const titles = screen.getAllByRole('status').map((toast) => toast.textContent)
    expect(titles).toHaveLength(3)
    expect(titles[0]).toContain('새 공시 · n_5')

    act(() => {
      vi.advanceTimersByTime(NOTICE_TOAST_MS)
    })
    expect(screen.queryAllByRole('status')).toHaveLength(0)
    expect(useNotificationsStore.getState().items).toHaveLength(5)
    vi.useRealTimers()
  })

  it('토스트를 누르면 가리키는 곳을 열고, 닫기를 누르면 그 토스트만 내려감', () => {
    render(<NotificationToasts />)
    act(() => {
      const store = useNotificationsStore.getState()
      store.arrive(arrival(notice('n_3', { link: { target: 'STOCK_ORDERS', symbol: samsung } })))
      store.arrive(arrival(notice('n_4', { title: '새 공시 · LG전자' })))
    })

    fireEvent.click(screen.getAllByRole('button', { name: '알림 닫기' })[1] as HTMLElement)
    expect(screen.getAllByRole('status')).toHaveLength(1)

    fireEvent.click(screen.getByRole('button', { name: /악재 공시 · 삼성전자/ }))
    expect(useStockStore.getState().current).toEqual(samsung)
    expect(useDrawersStore.getState().open).not.toContain('stockInfo')
    expect(screen.queryAllByRole('status')).toHaveLength(0)
  })

  it('사용자가 바뀌면 앞 사용자의 알림과 토스트를 지움', () => {
    act(() => useNotificationsStore.getState().arrive(arrival(notice('n_3'))))
    act(() => useSessionStore.getState().signOut())

    expect(useNotificationsStore.getState().items).toEqual([])
    expect(useNotificationsStore.getState().toasts).toEqual([])
    expect(useNotificationsStore.getState().unreadCount).toBe(0)
  })
})
