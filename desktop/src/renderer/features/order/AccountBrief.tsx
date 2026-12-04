import { useQuery } from '@tanstack/react-query'
import type { ApiPortfolioValuation } from '@renderer/generated/api-portfolio-valuation'
import { portfolioApi } from '@renderer/data/api/portfolio'
import { localClient } from '@renderer/data/client/LocalClient'
import { usePanelViewStore } from '@renderer/data/store/panelView'
import { usePanelsStore } from '@renderer/data/store/panels'
import { signedPercent } from '@renderer/features/portfolio/PortfolioPanel'
import { formatMoney, signOf } from '@renderer/shared/format/decimal'
import { maskIf } from '@renderer/shared/format/hidden'
import { HOLDINGS_REFRESH_MS, ORDER_QUERY_KEYS } from './OrderTabs'

type Money = { readonly amount: string; readonly currency: string }

/**
 * 3번 영역의 매수·매도 버튼 아래에 두는 본인 토스 계좌 요약.
 * 평가금액·평가손익은 원화 환산 합계이고, 매수금액과 매수 가능 현금은 통화별로 나란히 적음.
 * 숫자는 데몬이 계산한 값이며 보유 표와 같은 조회를 함께 씀. 금액 숨김이면 금액만 가림.
 */
export function AccountBrief() {
  const hide = usePanelViewStore((s) => s.view.hideAmounts)
  const isPanelOpen = usePanelsStore((s) => s.open.includes('portfolio'))
  const togglePanel = usePanelsStore((s) => s.toggle)
  const valuation = useQuery({
    queryKey: ORDER_QUERY_KEYS.holdings,
    queryFn: () => portfolioApi(localClient).valuation(),
    refetchInterval: HOLDINGS_REFRESH_MS,
    retry: false,
  })
  const account = valuation.data
  const money = (value: Money | null) =>
    value === null ? '—' : maskIf(hide, formatMoney(value.amount, value.currency))
  const moneyList = (values: readonly Money[]) =>
    values.length === 0 ? '—' : values.map(money).join(' · ')
  return (
    <section className="account-brief" aria-label="내 계좌">
      <header>
        <span className="field-label">내 계좌</span>
        {!isPanelOpen && (
          <button type="button" className="link small" onClick={() => togglePanel('portfolio')}>
            자세히
          </button>
        )}
      </header>
      {valuation.isError && <p className="warn small">계좌 자산을 불러오지 못했습니다</p>}
      {account !== undefined && (
        <dl className="account-brief-grid">
          <div>
            <dt>평가금액</dt>
            <dd className="num">{money(account.totalMarketValueKrw)}</dd>
          </div>
          <div>
            <dt>평가손익</dt>
            <dd className={`num ${signClass(account)}`}>
              {money(account.totalProfitLossKrw)}
              {account.totalReturnRate !== null && ` (${signedPercent(account.totalReturnRate)})`}
            </dd>
          </div>
          <div>
            <dt>매수금액</dt>
            <dd className="num">{moneyList(account.byMarket.map((m) => m.purchaseAmount))}</dd>
          </div>
          <div>
            <dt>매수 가능 현금</dt>
            <dd className="num">{moneyList(Object.values(account.cashBuyingPower))}</dd>
          </div>
        </dl>
      )}
    </section>
  )
}

function signClass(account: ApiPortfolioValuation): string {
  return account.totalProfitLossKrw === null ? '' : signOf(account.totalProfitLossKrw.amount)
}
