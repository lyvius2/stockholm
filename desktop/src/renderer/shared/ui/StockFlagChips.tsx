import type { ApiStockFlags } from '@renderer/generated/api-stock-flags'

/**
 * 종목 경고 칩.
 * 값을 모르는 항목(null)과 경고 조회 자체가 실패한 경우(flags null)는 "확인 필요"로 표시해
 * F7 제외 필터의 "모르면 제외"가 드러나게 함.
 */
export function StockFlagChips({ flags }: { readonly flags: ApiStockFlags | null }) {
  if (flags === null) return <span className="chip warn-chip">확인 필요</span>
  const chips: string[] = []
  if (flags.isInvestmentRisk) chips.push('투자위험')
  else if (flags.isInvestmentWarning) chips.push('투자경고')
  if (flags.isOverheated) chips.push('단기과열')
  if (flags.isLiquidationTrading) chips.push('정리매매')
  if (flags.isViStatic || flags.isViDynamic) chips.push('VI')
  if (flags.isTradingHalted === true) chips.push('거래정지')
  if (flags.isAdministrative === true) chips.push('관리')
  if (flags.hasUnknownWarning || flags.isTradingHalted === null || flags.isAdministrative === null)
    chips.push('확인 필요')
  return (
    <>
      {chips.map((chip) => (
        <span key={chip} className="chip warn-chip">
          {chip}
        </span>
      ))}
    </>
  )
}
