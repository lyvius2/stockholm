import type { ApiNotification } from '@renderer/generated/api-notifications'
import { useAppModalsStore } from '@renderer/data/store/appModals'
import { useDrawersStore } from '@renderer/data/store/drawers'
import { useNotificationsStore } from '@renderer/data/store/notifications'
import { useStockInfoViewStore } from '@renderer/data/store/stockInfoView'
import { useStockStore } from '@renderer/data/store/stock'

/**
 * 알림을 눌렀을 때: 읽음으로 표시하고 알림이 가리키는 곳을 엶.
 * 공시 알림은 그 종목으로 바꾸고 종목 정보 서랍의 공시 탭을, 연기금 알림은 연기금종목 모달을, 체결 알림은 그 종목을 엶.
 */
export function openNotification(notification: ApiNotification): void {
  const notifications = useNotificationsStore.getState()
  notifications.dismissToast(notification.id)
  if (!notification.isRead) void notifications.markRead([notification.id]).catch(() => undefined)
  const link = notification.link
  if (link === null) return
  if (link.target === 'PENSION_HOLDINGS') {
    useAppModalsStore.getState().open('pension')
    return
  }
  if (link.symbol === null) return
  useStockStore.getState().select(link.symbol)
  if (link.target === 'STOCK_DISCLOSURES') {
    useStockInfoViewStore.getState().show('disclosures')
    useDrawersStore.getState().openDrawer('stockInfo')
  }
}
