import { useAppModalsStore } from '@renderer/data/store/appModals'
import { RESTRICTED_BANNER_TEXT } from './restrictedMode'

/** 조회 제한 모드에서 꺼진 영역(차트·가격·급등락·주문 표)에 공통으로 표시하는 안내. */
export function RestrictedNotice() {
  const openAppModal = useAppModalsStore((s) => s.open)
  return (
    <div className="restricted-notice">
      <p className="placeholder">{RESTRICTED_BANNER_TEXT}</p>
      <button type="button" className="link" onClick={() => openAppModal('tossKey')}>
        지금 등록
      </button>
    </div>
  )
}
