import { useQuery } from '@tanstack/react-query'
import { knowledgeApi } from '@renderer/data/api/knowledge'
import { localClient } from '@renderer/data/client/LocalClient'
import { useStockStore } from '@renderer/data/store/stock'
import { useStockInfoViewStore } from '@renderer/data/store/stockInfoView'
import type { StreamSymbol } from '@renderer/data/stream/MarketStream'
import { DrawerFrame } from '@renderer/layout/DrawerFrame'
import { DisclosureList } from './DisclosureList'
import { DividendsTab } from './DividendsTab'
import { FinancialsTab } from './FinancialsTab'
import { IndustryTab, PeersTab } from './IndustryTabs'

/** 공시 감시는 10분마다 돌므로 화면은 1분마다 저장된 목록을 다시 읽음. */
export const DISCLOSURES_REFRESH_MS = 60_000

/**
 * 종목 정보 서랍(F15). 재무제표·배당·산업군·관련 종목·공시 탭이 동작함.
 * 국내 공시는 데몬이 모아 둔 것을, 미국 서류는 데몬이 그때 SEC에서 받은 것을 읽고, 재무제표는 데몬이 하루에 한 번 받아 둔 것을 읽음.
 * 정보 표시일 뿐 자동 주문의 입력이 아님.
 */
export function StockInfoDrawer() {
  const symbol = useStockStore((s) => s.current)
  const summary = useStockStore((s) => s.summary)
  if (symbol === null)
    return (
      <DrawerFrame kind="stockInfo" title="ⓘ 종목 정보">
        <p className="placeholder">종목을 고르면 재무제표와 공시가 보입니다</p>
      </DrawerFrame>
    )
  return <StockInfoOf symbol={symbol} name={summary?.name ?? symbol.code} />
}

function StockInfoOf({ symbol, name }: { readonly symbol: StreamSymbol; readonly name: string }) {
  // 종목을 바꿔도 보던 탭은 그대로 둠
  const tab = useStockInfoViewStore((s) => s.tab)
  const setTab = useStockInfoViewStore((s) => s.show)
  const isDomestic = symbol.market === 'KR'
  const disclosures = useQuery({
    queryKey: ['disclosures', symbol.market, symbol.code] as const,
    queryFn: () => knowledgeApi(localClient).disclosures(symbol),
    refetchInterval: DISCLOSURES_REFRESH_MS,
    retry: false,
  })
  const count = disclosures.data?.disclosures.length
  return (
    <DrawerFrame
      kind="stockInfo"
      title="ⓘ 종목 정보"
      subtitle={`${name} · ${symbol.code}`}
      footer={
        <>
          <span>출처 {isDomestic ? 'DART' : 'SEC EDGAR'}</span>
          <span>·</span>
          <span>
            {isDomestic
              ? '정정 공시는 원본을 덮지 않고 따로 쌓입니다'
              : '미국 서류는 서랍을 열 때 받아 10분 동안 기억합니다'}
          </span>
        </>
      }
    >
      <div className="chips" role="tablist" aria-label="종목 정보 탭">
        <button
          type="button"
          role="tab"
          className="chip"
          aria-selected={tab === 'financials'}
          onClick={() => setTab('financials')}
        >
          재무제표
        </button>
        <button
          type="button"
          role="tab"
          className="chip"
          aria-selected={tab === 'dividends'}
          onClick={() => setTab('dividends')}
        >
          배당
        </button>
        <button
          type="button"
          role="tab"
          className="chip"
          aria-selected={tab === 'industry'}
          onClick={() => setTab('industry')}
        >
          산업군
        </button>
        <button
          type="button"
          role="tab"
          className="chip"
          aria-selected={tab === 'peers'}
          onClick={() => setTab('peers')}
        >
          관련 종목
        </button>
        <button
          type="button"
          role="tab"
          className="chip"
          aria-selected={tab === 'disclosures'}
          onClick={() => setTab('disclosures')}
        >
          공시{count === undefined ? '' : ` ${count}`}
        </button>
      </div>
      {tab === 'financials' && <FinancialsTab symbol={symbol} />}
      {tab === 'dividends' && <DividendsTab symbol={symbol} />}
      {tab === 'industry' && <IndustryTab symbol={symbol} />}
      {tab === 'peers' && <PeersTab symbol={symbol} />}
      {tab === 'disclosures' && (
        <>
          {disclosures.isError && (
            <p className="warn small">공시 목록을 불러오지 못했습니다. 잠시 뒤 다시 열어 주세요</p>
          )}
          {disclosures.data !== undefined && (
            <DisclosureList disclosures={disclosures.data.disclosures} />
          )}
        </>
      )}
    </DrawerFrame>
  )
}
