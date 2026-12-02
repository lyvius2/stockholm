package banghak.stock.core.usecase

import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.trading.DaySummary
import banghak.stock.core.domain.trading.PriceChange
import banghak.stock.core.domain.trading.Quote

/** 가격 영역에 보일 하루 요약과 등락. */
interface LookupDaySummaryUseCase {
    /**
     * 가장 최근 거래일의 요약을 돌려줌.
     *
     * @throws banghak.stock.core.domain.error.MarketDataUnavailableException 일봉을 받지 못했거나 하나도 없으면
     * 발생함
     */
    fun summary(symbol: Symbol): DaySummary

    /**
     * 이미 읽어 둔 요약으로 현재가의 등락을 계산함.
     * 실시간 시세를 내보내는 길에서 쓰므로 증권사를 부르지 않으며, 그 종목의 요약을 아직 읽은 적이 없으면 null.
     */
    fun changeOf(quote: Quote): PriceChange?
}
