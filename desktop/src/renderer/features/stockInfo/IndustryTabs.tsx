import { useQuery, type UseQueryResult } from '@tanstack/react-query'
import type { ApiIndustry } from '@renderer/generated/api-industry'
import { knowledgeApi } from '@renderer/data/api/knowledge'
import { ApiError } from '@renderer/data/client/Client'
import { localClient } from '@renderer/data/client/LocalClient'
import { useStockStore } from '@renderer/data/store/stock'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import {
  formatDecimal,
  formatHundredMillions,
  formatPercentFromRatio,
  signOf,
} from '@renderer/shared/format/decimal'

/** 등락·수익률을 부호와 함께 적음. 모르면 줄표. */
function signedPercent(ratio: string | null): string {
  if (ratio === null) return '—'
  return `${signOf(ratio) === 'up' ? '+' : ''}${formatPercentFromRatio(ratio)}`
}

const signClass = (ratio: string | null) => (ratio === null ? 'flat' : signOf(ratio))

/** 산업군 탭과 관련 종목 탭이 같은 조회를 함께 씀(같은 값을 두 번 받지 않음). */
function useIndustry(symbol: StreamSymbol): UseQueryResult<ApiIndustry> {
  return useQuery({
    queryKey: ['fundamentals', 'industry', symbol.market, symbol.code] as const,
    queryFn: () => knowledgeApi(localClient).industry(symbol),
    enabled: symbol.market === 'KR',
    retry: false,
    staleTime: 10 * 60_000,
  })
}

function Unavailable({ error }: { readonly error: unknown }) {
  const isMissing = error instanceof ApiError && error.status === 404
  return (
    <p className={isMissing ? 'placeholder small' : 'warn small'}>
      {isMissing
        ? '이 종목의 산업 분류를 아직 받지 못했습니다. 상장 법인의 업종을 처음 모으는 데 한 시간쯤 걸립니다'
        : '산업군 정보를 불러오지 못했습니다. 잠시 뒤 다시 열어 주세요'}
    </p>
  )
}

/**
 * 종목 정보 서랍의 산업군 탭: 산업군 이름, 산업군 안 시가총액 순위, 최근 20거래일 수익률과 산업군 대비.
 * 산업군은 한국표준산업분류의 중분류이고 값은 한국거래소 일별 확정치를 데몬이 계산한 것임.
 */
export function IndustryTab({ symbol }: { readonly symbol: StreamSymbol }) {
  const industry = useIndustry(symbol)
  if (symbol.market !== 'KR')
    return <p className="placeholder small">미국 종목의 산업군은 준비 중입니다</p>
  if (industry.isPending) return <p className="placeholder small">산업군을 읽고 있습니다</p>
  if (industry.isError) return <Unavailable error={industry.error} />
  const data = industry.data
  return (
    <>
      <h4 className="drawer-heading">
        {data.industryName}
        <span className="chip">표준산업분류 {data.industryCode}</span>
      </h4>
      <dl className="summary-cells financial-cells" aria-label="산업군 요약">
        <div className="summary-cell">
          <dt>산업군 안 시가총액 순위</dt>
          <dd className="num">{data.rank}위</dd>
          <dd className="small num">상장 {data.memberCount}종목 중</dd>
        </div>
        <div className="summary-cell">
          <dt>20거래일 수익률</dt>
          <dd className={`num ${signClass(data.stockReturn)}`}>
            {signedPercent(data.stockReturn)}
          </dd>
          <dd className="small num">산업군 {signedPercent(data.industryReturn)}</dd>
        </div>
        <div className="summary-cell">
          <dt>산업군 대비</dt>
          <dd className={`num ${signClass(data.excessReturn)}`}>
            {data.excessReturn === null
              ? '—'
              : `${signedPercent(data.excessReturn).replace('%', '')}%p`}
          </dd>
          <dd className="small">종목 − 산업군</dd>
        </div>
      </dl>
      <p className="small financial-note">
        {data.asOf} 종가 기준입니다. 수익률은 시가총액의 변화율이고, 산업군 수익률은 두 날 모두
        거래된 종목의 시가총액 합으로 계산합니다. 우선주는 보통주의 자리로 보입니다.
      </p>
    </>
  )
}

/**
 * 종목 정보 서랍의 관련 종목 탭: 같은 산업군의 시가총액 상위 종목.
 * 행을 누르면 네 영역이 그 종목으로 바뀌고 서랍은 열린 채 그 종목으로 갱신됨.
 */
export function PeersTab({ symbol }: { readonly symbol: StreamSymbol }) {
  const industry = useIndustry(symbol)
  const select = useStockStore((s) => s.select)
  if (symbol.market !== 'KR')
    return <p className="placeholder small">미국 종목의 관련 종목은 준비 중입니다</p>
  if (industry.isPending) return <p className="placeholder small">관련 종목을 읽고 있습니다</p>
  if (industry.isError) return <Unavailable error={industry.error} />
  const { peers, industryName, asOf } = industry.data
  if (peers.length === 0)
    return <p className="placeholder small">같은 산업군에 상장된 다른 종목이 없습니다</p>
  return (
    <>
      <table className="order-table financial-table peers-table" aria-label="관련 종목">
        <thead>
          <tr>
            <th>종목</th>
            <th className="num">시가총액(억원)</th>
            <th className="num">종가</th>
            <th className="num">등락률</th>
          </tr>
        </thead>
        <tbody>
          {peers.map((peer) => (
            <tr key={peer.symbol.code}>
              <th scope="row">
                <button
                  type="button"
                  className="link"
                  aria-label={`${peer.name} 종목으로 이동`}
                  onClick={() => select(peer.symbol)}
                >
                  {peer.name}
                </button>{' '}
                <span className="small num">{peer.symbol.code}</span>
              </th>
              <td className="num">{formatHundredMillions(peer.marketCap.amount)}</td>
              <td className="num">{formatDecimal(peer.close.amount)}</td>
              <td className={`num ${signClass(peer.dayChange)}`}>
                {signedPercent(peer.dayChange)}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      <p className="small financial-note">
        {industryName}의 종목을 더 가까운 분류부터 시가총액이 큰 순서로 보입니다. {asOf} 종가
        기준이며 실시간 값이 아닙니다.
      </p>
    </>
  )
}
