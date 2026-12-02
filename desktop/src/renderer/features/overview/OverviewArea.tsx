import { useQuery } from '@tanstack/react-query'
import { knowledgeApi } from '@renderer/data/api/knowledge'
import { localClient } from '@renderer/data/client/LocalClient'
import { useCommunityStore } from '@renderer/data/store/community'
import { useDrawersStore } from '@renderer/data/store/drawers'
import { useStockStore } from '@renderer/data/store/stock'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import { NEWS_REFRESH_MS, NewsList } from '@renderer/features/community/CommunityDrawer'
import { DisclosureList } from '@renderer/features/stockInfo/DisclosureList'
import { DISCLOSURES_REFRESH_MS } from '@renderer/features/stockInfo/StockInfoDrawer'
import { formatHundredMillions, formatPercentFromRatio } from '@renderer/shared/format/decimal'

/** 개요에는 최근 몇 건만 보이고 나머지는 서랍에서 봄. */
const PREVIEW_COUNT = 5

/** 아직 만들지 않은 토론 테마. 자리만 보이고 누를 수 없음. */
const UPCOMING_THEMES = ['매수 토론', '매도 토론', '산업 동향'] as const

/**
 * 4번 영역의 종목 개요: 재무 한눈에 · 최근 공시 · 최근 뉴스.
 * 토론이 생기기 전까지 이 영역의 첫 화면이며, 서랍들이 쓰는 조회를 그대로 함께 씀(같은 값을 두 번 받지 않음).
 * 정보 표시일 뿐 자동 주문의 입력이 아님.
 */
export function OverviewArea() {
  const symbol = useStockStore((s) => s.current)
  if (symbol === null) return <p className="placeholder">종목을 고르면 개요가 보입니다</p>
  return <OverviewOf symbol={symbol} />
}

function OverviewOf({ symbol }: { readonly symbol: StreamSymbol }) {
  const openDrawer = useDrawersStore((s) => s.openDrawer)
  const openCommunity = useCommunityStore((s) => s.openFor)
  const isDomestic = symbol.market === 'KR'
  const financials = useQuery({
    queryKey: ['fundamentals', 'financials', symbol.market, symbol.code] as const,
    queryFn: () => knowledgeApi(localClient).financials(symbol),
    enabled: isDomestic,
    retry: false,
    staleTime: 60 * 60_000,
  })
  const disclosures = useQuery({
    queryKey: ['disclosures', symbol.market, symbol.code] as const,
    queryFn: () => knowledgeApi(localClient).disclosures(symbol),
    refetchInterval: DISCLOSURES_REFRESH_MS,
    retry: false,
  })
  const news = useQuery({
    queryKey: ['news', symbol.market, symbol.code] as const,
    queryFn: () => knowledgeApi(localClient).news(symbol),
    refetchInterval: NEWS_REFRESH_MS,
    retry: false,
  })
  const latest = financials.data?.years[0]
  return (
    <div className="overview-area">
      <div className="chips" role="tablist" aria-label="토론 영역 탭">
        <button type="button" role="tab" className="chip" aria-selected>
          개요
        </button>
        {UPCOMING_THEMES.map((theme) => (
          <button
            key={theme}
            type="button"
            role="tab"
            className="chip"
            aria-selected={false}
            disabled
            title="준비 중입니다"
          >
            {theme}
          </button>
        ))}
      </div>
      {latest !== undefined && (
        <section aria-label="재무 한눈에">
          <h4 className="drawer-heading">
            재무 한눈에 · {latest.year}
            <span className="spacer" />
            <button type="button" className="link" onClick={() => openDrawer('stockInfo')}>
              재무제표 보기
            </button>
          </h4>
          <dl className="summary-cells financial-cells">
            <div className="summary-cell">
              <dt>매출액(억원)</dt>
              <dd className="num">
                {latest.revenue === null ? '—' : formatHundredMillions(latest.revenue.amount)}
              </dd>
            </div>
            <div className="summary-cell">
              <dt>영업이익(억원)</dt>
              <dd className="num">
                {latest.operatingIncome === null
                  ? '—'
                  : formatHundredMillions(latest.operatingIncome.amount)}
              </dd>
            </div>
            <div className="summary-cell">
              <dt>ROE</dt>
              <dd className="num">
                {latest.returnOnEquity === null
                  ? '—'
                  : formatPercentFromRatio(latest.returnOnEquity)}
              </dd>
            </div>
          </dl>
        </section>
      )}
      <section aria-label="최근 공시">
        <h4 className="drawer-heading">
          최근 공시
          <span className="spacer" />
          <button type="button" className="link" onClick={() => openDrawer('stockInfo')}>
            전체 보기
          </button>
        </h4>
        {disclosures.isError && <p className="warn small">공시를 불러오지 못했습니다</p>}
        {disclosures.data !== undefined && (
          <DisclosureList disclosures={disclosures.data.disclosures.slice(0, PREVIEW_COUNT)} />
        )}
      </section>
      <section aria-label="최근 뉴스">
        <h4 className="drawer-heading">
          최근 뉴스
          {news.data?.isDelayed === true && <span className="chip warn-chip">지연</span>}
          <span className="spacer" />
          <button type="button" className="link" onClick={() => openCommunity(symbol)}>
            전체 보기
          </button>
        </h4>
        {news.isPending && <p className="placeholder small">뉴스를 찾고 있습니다</p>}
        {news.isError && <p className="warn small">뉴스를 불러오지 못했습니다</p>}
        {news.data !== undefined && <NewsList hits={news.data.hits.slice(0, PREVIEW_COUNT)} />}
      </section>
    </div>
  )
}
