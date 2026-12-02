package banghak.stock.engine.application.market

import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.trading.CandleInterval
import banghak.stock.core.domain.trading.DaySummary
import banghak.stock.core.domain.trading.PriceChange
import banghak.stock.core.domain.trading.Quote
import banghak.stock.core.usecase.LookupDaySummaryUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 최근 일봉 두 개로 하루 요약을 만들고, 마지막으로 읽은 요약을 종목별로 기억함.
 * 기억한 요약은 실시간 현재가에 등락을 붙이는 데 쓰이며, 화면이 그 종목을 보는 동안 1분마다 다시 읽혀 새 거래일로 넘어감.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class DaySummaryService(private val candles: CandleHistory) : LookupDaySummaryUseCase {
    private val latest = ConcurrentHashMap<Symbol, DaySummary>()

    override fun summary(symbol: Symbol): DaySummary {
        val result = candles.page(symbol, CandleInterval.DAY_1, null, RECENT_DAILY_CANDLES, MAX_AGE)
        val summary =
            DaySummary.of(symbol, result.page.candles, result.isDelayed)
                ?: throw MarketDataUnavailableException("일봉이 없어 하루 요약을 만들 수 없습니다: $symbol")
        latest[symbol] = summary
        return summary
    }

    override fun changeOf(quote: Quote): PriceChange? =
        latest[quote.symbol]?.changeOf(quote.last, quote.asOf)

    companion object {
        private const val RECENT_DAILY_CANDLES = 2

        // 오늘 일봉의 고가·저가·거래량은 장중에 계속 바뀌므로 1분이 지나면 다시 받음
        private val MAX_AGE: Duration = Duration.ofMinutes(1)
    }
}
