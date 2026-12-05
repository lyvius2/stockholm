import { useQuery } from '@tanstack/react-query'
import type { ApiSymbolNews } from '@renderer/generated/api-symbol-news'
import { knowledgeApi } from '@renderer/data/api/knowledge'
import { marketApi } from '@renderer/data/api/market'
import { localClient } from '@renderer/data/client/LocalClient'
import { useCommunityStore } from '@renderer/data/store/community'
import { useStockStore } from '@renderer/data/store/stock'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import { DrawerFrame } from '@renderer/layout/DrawerFrame'
import { openExternal } from '@renderer/shared/openExternal'
import { openReader } from '@renderer/shared/openReader'
import { communityLinksOf } from './communityLinks'
import { ShortInterestCard } from './ShortInterestCard'
import { TradingTrendCard } from './TradingTrendCard'

/** 데몬은 종목별로 10분에 한 번만 새 기사를 받으므로 화면은 5분마다 목록을 다시 읽음. */
export const NEWS_REFRESH_MS = 5 * 60_000

type NewsHit = ApiSymbolNews['hits'][number]

/**
 * 종목 커뮤니티 서랍(F12). 외부 커뮤니티로 가는 링크, 수급(국내는 수급 요약, 미국은 공매도 잔고), 뉴스 목록을 보임.
 * 종목 행의 💬로 열면 네 영역은 그대로 두고 그 종목을 보이고, 상단 바 버튼으로 열면 네 영역의 종목을 따라감.
 * 정보 표시일 뿐 자동 주문의 입력이 아님.
 */
export function CommunityDrawer() {
  const target = useCommunityStore((s) => s.target)
  const current = useStockStore((s) => s.current)
  const symbol = target ?? current
  if (symbol === null)
    return (
      <DrawerFrame kind="community" title="💬 커뮤니티">
        <p className="placeholder">종목을 고르면 뉴스와 커뮤니티 링크가 보입니다</p>
      </DrawerFrame>
    )
  return <CommunityOf symbol={symbol} />
}

function CommunityOf({ symbol }: { readonly symbol: StreamSymbol }) {
  const stock = useQuery({
    queryKey: ['stocks', 'summary', symbol.market, symbol.code] as const,
    queryFn: () => marketApi(localClient).findStock(symbol),
    staleTime: Infinity,
    retry: false,
  })
  const news = useQuery({
    queryKey: ['news', symbol.market, symbol.code] as const,
    queryFn: () => knowledgeApi(localClient).news(symbol),
    refetchInterval: NEWS_REFRESH_MS,
    retry: false,
  })
  return (
    <DrawerFrame
      kind="community"
      title="💬 커뮤니티"
      subtitle={`${stock.data?.name ?? symbol.code} · ${symbol.code}`}
      footer={
        <>
          <span>링크와 기사는 외부 브라우저에서 열립니다</span>
          <span>·</span>
          <span>뉴스는 종목 이름으로 찾은 최신 기사입니다</span>
        </>
      }
    >
      <section aria-label="외부 커뮤니티">
        <h4 className="drawer-heading">커뮤니티 바로 가기</h4>
        <div className="drawer-actions">
          {communityLinksOf(symbol).map((link) => (
            <button key={link.label} type="button" onClick={() => openExternal(link.url)}>
              {link.label} ↗
            </button>
          ))}
        </div>
      </section>
      {symbol.market === 'KR' ? (
        <TradingTrendCard symbol={symbol} />
      ) : (
        <ShortInterestCard symbol={symbol} />
      )}
      <section aria-label="뉴스">
        <h4 className="drawer-heading">
          뉴스
          {news.data?.isDelayed === true && <span className="chip warn-chip">지연</span>}
        </h4>
        {news.isPending && <p className="placeholder small">뉴스를 찾고 있습니다</p>}
        {news.isError && (
          <p className="warn small">뉴스를 불러오지 못했습니다. 잠시 뒤 다시 열어 주세요</p>
        )}
        {news.data !== undefined && <NewsList hits={news.data.hits} />}
      </section>
      <section aria-label="준비 중인 항목">
        <h4 className="drawer-heading">가족 메모</h4>
        <p className="placeholder small">준비 중입니다</p>
      </section>
    </DrawerFrame>
  )
}

/** 기사 목록. 행을 누르면 기사를 외부 브라우저에서 엶. */
export function NewsList({ hits }: { readonly hits: readonly NewsHit[] }) {
  if (hits.length === 0) return <p className="placeholder small">찾은 기사가 없습니다</p>
  return (
    <ol className="disclosure-rows" aria-label="뉴스 목록">
      {hits.map((hit) => (
        <li key={hit.documentId} className="disclosure-row">
          <button
            type="button"
            className="disclosure-open"
            aria-label={`${hit.title} 기사 열기`}
            disabled={hit.url === null}
            onClick={() => {
              if (hit.url !== null) openReader(hit.url)
            }}
          >
            <span className="disclosure-title">{hit.title}</span>
            <span className="disclosure-meta small">{publishedLabel(hit.publishedAt)}</span>
          </button>
        </li>
      ))}
    </ol>
  )
}

function publishedLabel(iso: string): string {
  return new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).format(new Date(iso))
}
