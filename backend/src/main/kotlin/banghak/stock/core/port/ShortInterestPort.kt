package banghak.stock.core.port

import banghak.stock.core.domain.market.FreeFloat
import banghak.stock.core.domain.market.ShortInterestReport
import banghak.stock.core.domain.market.Symbol

/**
 * 미국 종목의 공매도 잔고와 유동 주식 수의 출처.
 * 두 조회 모두 출처에 닿지 못했거나 오류를 받으면 `MarketDataUnavailableException`을, 키가 없으면 `SecretMissingException`을
 * 던짐.
 */
interface ShortInterestPort {
    /**
     * 결제일이 늦은 순으로 [count]건.
     * 보고가 없는 종목은 빈 목록임.
     */
    fun recentReports(symbol: Symbol, count: Int): List<ShortInterestReport>

    /**
     * 가장 최근의 유동 주식 수.
     * 출처에 없는 종목은 null임.
     */
    fun freeFloat(symbol: Symbol): FreeFloat?
}
