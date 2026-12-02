import type { StreamSymbol } from '@renderer/data/stream/MarketStream'

export interface CommunityLink {
  readonly label: string
  readonly url: string
}

/**
 * 종목의 외부 커뮤니티 주소.
 * 남의 페이지를 우리 창 안에 띄우지 않고 외부 브라우저로만 엶.
 * 주소는 2026-12-03에 실제로 열리는 것을 확인한 형식임.
 */
export function communityLinksOf(symbol: StreamSymbol): readonly CommunityLink[] {
  const code = encodeURIComponent(symbol.code)
  if (symbol.market === 'KR')
    return [
      {
        label: '네이버 종목토론실',
        url: `https://finance.naver.com/item/board.naver?code=${code}`,
      },
      { label: '토스증권 커뮤니티', url: `https://www.tossinvest.com/stocks/A${code}/community` },
    ]
  return [
    { label: 'StockTwits', url: `https://stocktwits.com/symbol/${code}` },
    { label: 'Yahoo Finance 토론', url: `https://finance.yahoo.com/quote/${code}/community/` },
    { label: 'Reddit 검색', url: `https://www.reddit.com/search/?q=${code}%20stock` },
  ]
}
