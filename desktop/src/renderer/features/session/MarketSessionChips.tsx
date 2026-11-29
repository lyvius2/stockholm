import { useQuery } from '@tanstack/react-query'
import type { ApiMarketSessions } from '@renderer/generated/api-market-sessions'
import { marketApi } from '@renderer/data/api/market'
import { localClient } from '@renderer/data/client/LocalClient'

type SessionState = ApiMarketSessions['sessions'][number]

const SESSION_LABELS: Record<SessionState['session'], string> = {
  DAY_MARKET: '데이마켓',
  PRE: '프리마켓',
  REGULAR: '정규장',
  AFTER: '애프터마켓',
  CLOSED: '장 마감',
}

/** 세션 경계는 분 단위라 30초마다 다시 물으면 충분함. */
const REFRESH_MS = 30_000
const MARKETS = ['KR', 'US'] as const

/** 상단 바 2행의 장 상태 칩 둘(KR·US). 달력을 모르면 "—"로 두어 휴장으로 보이지 않게 함. */
export function MarketSessionChips({ isActive }: { readonly isActive: boolean }) {
  const sessions = useQuery({
    queryKey: ['market', 'sessions'] as const,
    queryFn: () => marketApi(localClient).sessions(),
    enabled: isActive,
    refetchInterval: REFRESH_MS,
    retry: false,
  })
  return (
    <>
      {MARKETS.map((market) => {
        const state = sessions.data?.sessions.find((s) => s.market === market)
        const label = state === undefined || !state.isKnown ? '—' : SESSION_LABELS[state.session]
        const isOpen = state?.isKnown === true && state.session !== 'CLOSED'
        return (
          <span key={market} className={isOpen ? 'chip session-open' : 'chip'}>
            {market} {label}
          </span>
        )
      })}
    </>
  )
}
