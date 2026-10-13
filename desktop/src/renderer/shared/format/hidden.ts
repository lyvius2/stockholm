/** 금액 숨김 모드(가족이 옆에 있을 때)의 가림 표기. 수익률은 가리지 않음. */
export const HIDDEN_AMOUNT = '••••'

export function maskIf(isHidden: boolean, text: string): string {
  return isHidden ? HIDDEN_AMOUNT : text
}
