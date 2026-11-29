package banghak.stock.core.usecase

import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.MarketSession

/**
 * 장 달력을 미리 받아 저장함.
 * 차트의 세션 경계를 나누려면 지난 날의 달력이 많이 필요한데, 달력 호출은 초당 3회로 제한되어 그때 받으면 느림.
 */
interface SyncMarketCalendarUseCase {
    /** 최근 거래일과 오늘·내일의 달력 중 없는 것을 받아 저장함. */
    fun syncRecent()
}

/**
 * 시장 하나의 지금 장 상태.
 *
 * @property isKnown 오늘 달력을 알고 있는지. false면 [session]은 믿을 수 없는 CLOSED임
 */
data class MarketSessionState(val market: Market, val session: MarketSession, val isKnown: Boolean)

/** 상단 바의 장 상태 칩이 보는 값. */
interface LookupMarketSessionsUseCase {
    /** 모든 시장의 지금 장 상태를 돌려줌. */
    fun current(): List<MarketSessionState>
}
