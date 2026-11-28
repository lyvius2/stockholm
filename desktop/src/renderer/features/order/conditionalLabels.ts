import type {
  ApiConditionLegRecordStatus,
  ConditionalOrderStatus,
  Type as ConditionalType,
} from '@renderer/generated/api-conditional-orders'
import type { ApiConditionalOrderPlacement } from '@renderer/generated/api-conditional-order-placement'

export const CONDITIONAL_TYPE_LABEL: Record<ConditionalType, string> = {
  SINGLE: 'SINGLE · 조건 하나',
  OCO: 'OCO · 익절/손절 둘 중 하나',
  OTO: 'OTO · 매수 뒤 매도',
}

export const CONDITIONAL_STATUS_LABEL: Record<ConditionalOrderStatus, string> = {
  WATCHING: '감시 중',
  PAUSED: '일시 중지',
  ORDERING: '주문 중',
  ORDERED: '주문됨',
  COMPLETED: '완료',
  EXPIRED: '만료',
}

export const LEG_STATUS_LABEL: Record<ApiConditionLegRecordStatus, string> = {
  WATCHING: '감시 중',
  HOLDING: '대기',
  PAUSED: '일시 중지',
  ORDERING: '주문 중',
  ORDERED: '주문됨',
  COMPLETED: '완료',
  EXPIRED: '만료',
  CANCELED: '취소',
}

export const PLACEMENT_STATE_LABEL: Record<ApiConditionalOrderPlacement['state'], string> = {
  REGISTERED: '조건주문이 등록되었습니다',
  PENDING: '확인 중 — 조건주문 목록에서 결과를 확인하고 있습니다',
  NEEDS_REVIEW: '직접 확인이 필요합니다 — 토스 앱에서 조건주문이 등록됐는지 확인하세요',
}
