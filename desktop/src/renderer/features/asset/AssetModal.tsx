import { useQuery } from '@tanstack/react-query'
import { useState } from 'react'
import type { ApiAssetConsent } from '@renderer/generated/api-asset-consent'
import type {
  ApiAssetSnapshot,
  ApiAssetTotals,
  ApiExternalAsset,
  Kind,
} from '@renderer/generated/api-asset-snapshot'
import type { ApiUser } from '@renderer/generated/api-user'
import { assetsApi } from '@renderer/data/api/assets'
import { ApiError } from '@renderer/data/client/Client'
import { localClient } from '@renderer/data/client/LocalClient'
import { AppModal } from '@renderer/layout/AppModal'
import { formatDecimal, formatMoney, signOf } from '@renderer/shared/format/decimal'
import { dateLabel, shortDateTimeLabel } from '@renderer/shared/format/instant'
import { ASSET_SNAPSHOT_QUERY_KEY, errorText, useAssetConsent } from './useAssetConsent'

const KIND_LABELS: Record<Kind, string> = {
  DEPOSIT: '입출금',
  SAVINGS: '예적금',
  SECURITIES: '증권',
  FUND: '펀드',
  CARD: '카드',
  INSURANCE: '보험',
  LOAN: '대출',
  OTHER: '기타',
}
const DEBT_KINDS: ReadonlySet<Kind> = new Set<Kind>(['CARD', 'LOAN'])
const FOOT_NOTE =
  '금융결제원 동의 범위 안의 계좌만 보입니다 · 계좌번호는 끝 4자리만 표시합니다 · 이 화면의 데이터는 저장·동기화하지 않습니다 · 동의 철회는 회원정보 변경에서 할 수 있습니다'

function isConsentRequired(error: unknown): boolean {
  return error instanceof ApiError && error.status === 428
}

/**
 * 자산 모달(F16): 금융결제원 동의 범위의 본인 계좌와 요약 3칸.
 * 금액은 데몬이 합산한 값을 표기만 하고, 동의가 없거나 만료되면 안내 카드로 바뀜.
 * 조회 결과는 데몬 메모리에만 있고 새로고침은 데몬이 1분 간격으로 제한함.
 */
export function AssetModal({ user }: { readonly user: ApiUser }) {
  const { consent, message, start, recheck } = useAssetConsent()
  const isActive = consent.data?.status === 'ACTIVE'
  const snapshot = useQuery({
    queryKey: ASSET_SNAPSHOT_QUERY_KEY,
    queryFn: () => assetsApi(localClient).assets(),
    enabled: isActive,
    retry: false,
  })
  const [refreshNotice, setRefreshNotice] = useState<string | null>(null)

  async function refresh() {
    const previousFetchedAt = snapshot.data?.fetchedAt
    const result = await snapshot.refetch()
    // 조회 실패(오류·stale인 직전 결과)는 1분 캐시가 아니므로 안내하지 않음. 그때는 오류문·직전 결과 칩이 상황을 알림
    const isUnchangedCache =
      !result.isError &&
      result.data !== undefined &&
      !result.data.isStale &&
      result.data.fetchedAt === previousFetchedAt
    setRefreshNotice(isUnchangedCache ? '1분 안에 다시 조회하면 직전 결과를 보여줍니다' : null)
  }

  const needsConsent =
    consent.data !== undefined && (!isActive || isConsentRequired(snapshot.error))

  return (
    <AppModal
      kind="asset"
      title={`💰 내 자산 · ${user.displayName}`}
      subtitle={snapshot.data !== undefined ? <FetchedLabel snapshot={snapshot.data} /> : undefined}
    >
      <div className="asset-toolbar">
        <ConsentChip consent={consent.data} />
        {snapshot.data?.isStale === true && (
          <span className="chip warn-chip" title="이번 조회에 실패해 직전 결과를 보여줍니다">
            직전 결과
          </span>
        )}
        <span className="spacer" />
        {isActive && (
          <button type="button" disabled={snapshot.isFetching} onClick={() => void refresh()}>
            새로고침
          </button>
        )}
      </div>
      {refreshNotice !== null && (
        <p className="small" role="status">
          {refreshNotice}
        </p>
      )}
      {consent.isError && (
        <p className="warn" role="alert">
          {errorText(consent.error)}
        </p>
      )}
      {needsConsent ? (
        <ConsentCard
          consent={consent.data}
          message={message}
          onStart={() => void start()}
          onRecheck={recheck}
        />
      ) : (
        <AssetBody snapshot={snapshot} />
      )}
      <p className="small asset-foot">{FOOT_NOTE}</p>
    </AppModal>
  )
}

function FetchedLabel({ snapshot }: { readonly snapshot: ApiAssetSnapshot }) {
  return <>금융결제원 · {shortDateTimeLabel(snapshot.fetchedAt)} 조회</>
}

function ConsentChip({ consent }: { readonly consent: ApiAssetConsent | undefined }) {
  if (consent === undefined) return <span className="chip">동의 상태 확인 중</span>
  if (consent.status === 'ACTIVE')
    return (
      <span className="chip selected">
        동의 유효{consent.expiresAt === null ? '' : ` · 만료 ${dateLabel(consent.expiresAt)}`}
      </span>
    )
  return <span className="chip">{consent.status === 'EXPIRED' ? '동의 만료' : '미동의'}</span>
}

function ConsentCard({
  consent,
  message,
  onStart,
  onRecheck,
}: {
  readonly consent: ApiAssetConsent | undefined
  readonly message: string | null
  readonly onStart: () => void
  readonly onRecheck: () => void
}) {
  const lead =
    consent?.status === 'EXPIRED'
      ? '금융결제원 계좌통합 동의가 만료되었습니다. 다시 동의하면 브라우저에서 동의 화면이 열립니다.'
      : '금융결제원 계좌통합 동의가 필요합니다. 브라우저에서 동의 화면이 열립니다.'
  return (
    <section className="consent-card" aria-label="금융결제원 동의">
      <p className="lead">{lead}</p>
      <p className="small">
        토큰은 이 Mac의 Keychain에만 저장되고 화면에는 나오지 않습니다. 동의 범위 밖의 계좌는 보이지
        않습니다.
      </p>
      <div className="actions">
        <button type="button" className="primary" onClick={onStart}>
          브라우저에서 동의하기
        </button>
        <button type="button" onClick={onRecheck}>
          동의 확인
        </button>
      </div>
      {message !== null && (
        <p className="small" role="status">
          {message}
        </p>
      )}
    </section>
  )
}

function AssetBody({
  snapshot,
}: {
  readonly snapshot: {
    readonly data: ApiAssetSnapshot | undefined
    readonly error: unknown
    readonly isError: boolean
  }
}) {
  if (snapshot.isError)
    return (
      <p className="warn" role="alert">
        {errorText(snapshot.error)}
      </p>
    )
  if (snapshot.data === undefined) return <p className="placeholder">자산을 불러오는 중…</p>
  return (
    <>
      <Totals totals={snapshot.data.totals} />
      <AssetTable assets={snapshot.data.assets} />
    </>
  )
}

function Totals({ totals }: { readonly totals: ApiAssetTotals }) {
  const hasDebt = signOf(totals.debt.amount) !== 'flat'
  return (
    <dl className="asset-summary">
      <div>
        <dt>총자산</dt>
        <dd className="num">{formatMoney(totals.assetTotal.amount, totals.assetTotal.currency)}</dd>
        {hasDebt && (
          <span className="small">
            부채 −{formatMoney(totals.debt.amount, totals.debt.currency)} 별도
          </span>
        )}
      </div>
      <div>
        <dt>현금성</dt>
        <dd className="num">{formatMoney(totals.cash.amount, totals.cash.currency)}</dd>
        <span className="small">입출금·예적금</span>
      </div>
      <div>
        <dt>투자</dt>
        <dd className="num">{formatMoney(totals.investment.amount, totals.investment.currency)}</dd>
        <span className="small">증권·펀드·보험 해약환급금 포함</span>
      </div>
      {totals.uncountedAccounts > 0 && (
        <p className="small asset-uncounted">잔액 미조회 {totals.uncountedAccounts}건 제외</p>
      )}
    </dl>
  )
}

function AssetTable({ assets }: { readonly assets: readonly ApiExternalAsset[] }) {
  if (assets.length === 0) return <p className="placeholder">동의 범위 안에 계좌가 없습니다</p>
  return (
    <div className="table-scroll">
      <table className="order-table" aria-label="기관별 계좌">
        <thead>
          <tr>
            <th>기관</th>
            <th>계좌</th>
            <th>종류</th>
            <th className="num">잔액</th>
            <th>통화</th>
            <th>갱신</th>
          </tr>
        </thead>
        <tbody>
          {assets.map((asset, index) => (
            <AssetRow key={`${asset.institution}-${asset.maskedAccount}-${index}`} asset={asset} />
          ))}
        </tbody>
      </table>
    </div>
  )
}

function AssetRow({ asset }: { readonly asset: ApiExternalAsset }) {
  const isDebt = DEBT_KINDS.has(asset.kind)
  return (
    <tr>
      <td>{asset.institution}</td>
      <td className="num">{asset.maskedAccount}</td>
      <td>{KIND_LABELS[asset.kind]}</td>
      <td className={`num${isDebt ? ' down' : ''}`}>
        {asset.balance === null
          ? '미동의'
          : `${isDebt ? '−' : ''}${formatDecimal(asset.balance.amount)}`}
      </td>
      <td>{asset.balance?.currency ?? '—'}</td>
      <td>{shortDateTimeLabel(asset.asOf)}</td>
    </tr>
  )
}
