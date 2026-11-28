package banghak.stock.core.usecase

import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.portfolio.CapitalGainsEstimate
import banghak.stock.core.domain.portfolio.HistoryDates
import banghak.stock.core.domain.portfolio.PeriodUnit
import banghak.stock.core.domain.portfolio.RealizedHistory
import banghak.stock.core.domain.portfolio.TradeGroup
import banghak.stock.core.domain.trading.OrderListing

/**
 * 거래내역 조회 조건.
 * 날짜는 시장마다 그 시장의 시간대로 해석함.
 * [market]이 null이면 전체 시장(두 시장 각각의 구간)을 대상으로 함.
 */
data class HistoryQuery(val dates: HistoryDates, val unit: PeriodUnit, val market: Market?)

/**
 * 거래내역 패널(F20): 손익(F2) · 체결내역(F14) · 매매내역.
 * 원천은 로컬 캐시(`broker_order`)와 lot 소진 기록(`lot_disposal`)이며 토스를 부르지 않음.
 */
interface LookupTradeHistoryUseCase {
    /** 기간 안에 소진된 lot 기록을 묶음 단위로 돌려줌. */
    fun realized(userId: UserId, query: HistoryQuery): RealizedHistory

    /** 기간 안에 닫힌 주문과 지금 열려 있는 주문 전부를 돌려줌(묶지 않음, 최신순). */
    fun orders(userId: UserId, query: HistoryQuery): List<OrderListing>

    /** 기간 안에 체결된 주문(열린 부분 체결 포함)을 묶음 단위로 돌려줌(lot 매칭 없음). */
    fun trades(userId: UserId, query: HistoryQuery): List<TradeGroup>

    /** 그 해(한국 시간)의 미국 종목 양도세 안내를 돌려줌. */
    fun capitalGains(userId: UserId, year: Int): CapitalGainsEstimate
}
