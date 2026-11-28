package banghak.stock.core.port

import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.portfolio.HistoryRange
import banghak.stock.core.domain.portfolio.Lot
import banghak.stock.core.domain.portfolio.LotDisposal
import banghak.stock.core.domain.portfolio.RealizedTrade
import java.time.Instant

/**
 * lot 저장소.
 * 모든 조회는 사용자 범위 안에서만 동작함.
 */
interface LotStorePort {
    /** 이 사용자·시장의 미청산 lot. */
    fun openLots(userId: UserId, market: Market): List<Lot>

    /**
     * 새 lot을 남김.
     * [brokerOrderId]는 매수 주문 번호이며 기초 lot이면 null임.
     */
    fun saveOpened(lot: Lot, brokerOrderId: String?)

    /**
     * 매도로 잔여 수량이 줄어든 lot을 남김.
     * 잔여 수량이 0이면 [at] 시각에 청산됨.
     */
    fun saveReduced(lots: List<Lot>, at: Instant)

    fun saveDisposals(userId: UserId, symbol: Symbol, disposals: List<LotDisposal>, at: Instant)

    /**
     * 기간 안에 소진된 기록(소진 시각 오름차순).
     * [market]이 null이면 전체 시장을 대상으로 함.
     */
    fun findDisposals(userId: UserId, range: HistoryRange, market: Market?): List<RealizedTrade>
}
