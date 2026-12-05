package banghak.stock.core.usecase

import banghak.stock.core.domain.market.ShortInterestView
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.market.TradingTrendView

/**
 * 종목 커뮤니티 서랍의 수급 요약(F12).
 * 공용 데이터라 세션만 있으면 되며, 정보 표시일 뿐 자동 주문의 입력이 아님.
 */
interface BrowseTradingTrendUseCase {
    /**
     * 한 종목의 수급 요약을 돌려줌.
     *
     * @param symbol 국내 종목
     * @return 수급 요약. 새로 받지 못했으면 저장해 둔 기록으로 만들고 지연으로 표시함
     * @throws banghak.stock.core.domain.error.InvalidValueException 국내 종목이 아니면 발생함
     */
    fun trend(symbol: Symbol): TradingTrendView
}

/**
 * 종목 커뮤니티 서랍의 미국 수급 심리(공매도 잔고, F12).
 * 공용 데이터라 세션만 있으면 되며, 정보 표시일 뿐 자동 주문의 입력이 아님.
 */
interface BrowseShortInterestUseCase {
    /**
     * 한 종목의 공매도 잔고 요약을 돌려줌.
     *
     * @param symbol 미국 종목
     * @return 공매도 잔고 요약. 새로 받지 못했으면 전에 받은 값으로 답하고 지연으로 표시함
     * @throws banghak.stock.core.domain.error.InvalidValueException 미국 종목이 아니면 발생함
     * @throws banghak.stock.core.domain.error.MarketDataUnavailableException 받지 못했고 전에 받은 값도 없으면
     * 발생함
     */
    fun shortInterest(symbol: Symbol): ShortInterestView
}
