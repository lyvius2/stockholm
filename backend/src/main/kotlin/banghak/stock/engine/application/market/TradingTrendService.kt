package banghak.stock.engine.application.market

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.market.TradingTrend
import banghak.stock.core.domain.market.TradingTrendView
import banghak.stock.core.port.TradingTrendPort
import banghak.stock.core.port.TradingTrendStorePort
import banghak.stock.core.usecase.BrowseTradingTrendUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 종목 커뮤니티 서랍의 수급 요약을 만듦.
 * 서랍을 연 종목만 그때 받아 저장하고, 요약은 언제나 저장한 기록으로 만듦.
 * 어떤 사용자가 어떤 종목을 봤는지는 남기지 않음(종목별 마지막 조회 시각만 기억함).
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class TradingTrendService(
    private val source: TradingTrendPort,
    private val store: TradingTrendStorePort,
    private val clock: Clock,
) : BrowseTradingTrendUseCase {
    private val refreshes = ConcurrentHashMap<Symbol, Refresh>()
    private val locks = ConcurrentHashMap<Symbol, ReentrantLock>()

    override fun trend(symbol: Symbol): TradingTrendView {
        if (symbol.market != Market.KR) throw InvalidValueException("수급은 국내 종목만 볼 수 있습니다")
        val isDelayed = !refreshIfDue(symbol).isSucceeded
        val summary = TradingTrend(store.recent(symbol, TradingTrend.FETCH_DAYS)).summary()
        return TradingTrendView(summary, isDelayed)
    }

    // 같은 종목의 수집은 한 번에 하나만 함.
    // 동시에 들어온 요청은 앞선 수집이 끝나기를 기다렸다가 그 결과를 함께 씀(중복 호출과 같은 행의 동시 저장을 막음).
    private fun refreshIfDue(symbol: Symbol): Refresh =
        locks
            .computeIfAbsent(symbol) { ReentrantLock() }
            .withLock {
                val now = clock.instant()
                val last = refreshes[symbol]
                if (last != null && last.nextFetchAt.isAfter(now)) return last
                fetch(symbol).also { refreshes[symbol] = it }
            }

    // 다음 조회 시각은 수집이 끝난 때부터 셈.
    // 출처의 호출 대기로 수집이 길어지면 시작 시각 기준의 대기는 끝나기도 전에 지나가 버림
    private fun fetch(symbol: Symbol): Refresh =
        try {
            val days = source.recent(symbol, TradingTrend.FETCH_DAYS)
            store.save(symbol, days, clock.instant())
            Refresh(clock.instant().plus(FETCH_INTERVAL), isSucceeded = true)
        } catch (e: MarketDataUnavailableException) {
            log.warn("{} 수급을 새로 받지 못했다: {}", symbol, e.message)
            Refresh(clock.instant().plus(RETRY_AFTER_FAILURE), isSucceeded = false)
        }

    /**
     * 마지막 수집의 결과와 다음에 다시 받을 시각.
     * 실패했으면 다시 받기 전까지 지연으로 남음.
     */
    private data class Refresh(val nextFetchAt: Instant, val isSucceeded: Boolean)

    companion object {
        // 장중 잠정치가 바뀌는 것을 따라가되 토스 수급 한도(초당 10)를 아끼는 간격
        private val FETCH_INTERVAL: Duration = Duration.ofMinutes(10)
        private val RETRY_AFTER_FAILURE: Duration = Duration.ofMinutes(1)
        private val log = LoggerFactory.getLogger(TradingTrendService::class.java)
    }
}
