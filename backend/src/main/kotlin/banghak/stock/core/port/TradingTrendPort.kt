package banghak.stock.core.port

import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.market.TradingTrendDay
import java.time.Instant

/**
 * 종목별 일별 수급(투자자별 순매수·외국인 보유·공매도·신용·프로그램)의 출처.
 * 국내 종목만 제공됨.
 */
fun interface TradingTrendPort {
    /**
     * 최근 [days]일의 기록을 최신순으로 돌려줌.
     *
     * @param symbol 국내 종목
     * @param days 받을 거래일 수
     * @return 날짜가 늦은 순의 일별 기록. 기록이 없는 종목은 빈 목록임
     * @throws banghak.stock.core.domain.error.MarketDataUnavailableException 출처에 닿지 못했거나 오류를 받았으면
     * 발생함
     */
    fun recent(symbol: Symbol, days: Int): List<TradingTrendDay>
}

/**
 * 받아 둔 일별 수급 기록(`sentiment_snapshot`).
 * 출처에 닿지 못할 때의 대신이자, 토론이 과거 기준 시점의 수급을 다시 읽는 곳임.
 */
interface TradingTrendStorePort {
    /** 종목·날짜가 같은 기록은 새 값으로 바꿈(장중 잠정치가 저녁에 확정치로 바뀜). */
    fun save(symbol: Symbol, days: List<TradingTrendDay>, fetchedAt: Instant)

    /** 날짜가 늦은 순으로 [limit]건. */
    fun recent(symbol: Symbol, limit: Int): List<TradingTrendDay>
}
