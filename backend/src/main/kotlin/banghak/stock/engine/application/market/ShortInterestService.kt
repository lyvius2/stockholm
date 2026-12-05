package banghak.stock.engine.application.market

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.ShortInterestSummary
import banghak.stock.core.domain.market.ShortInterestView
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.ShortInterestPort
import banghak.stock.core.usecase.BrowseShortInterestUseCase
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
 * 종목 커뮤니티 서랍의 미국 공매도 잔고 요약을 만듦.
 * 서랍을 연 종목만 그때 받아 메모리에만 두고, 저장하지 않음(출처 약관의 저장 조건을 확인하기 전임).
 * 어떤 사용자가 어떤 종목을 봤는지는 남기지 않음.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class ShortInterestService(private val source: ShortInterestPort, private val clock: Clock) :
    BrowseShortInterestUseCase {
    private val refreshes = ConcurrentHashMap<Symbol, Refresh>()
    private val locks = ConcurrentHashMap<Symbol, ReentrantLock>()

    override fun shortInterest(symbol: Symbol): ShortInterestView {
        if (symbol.market != Market.US) throw InvalidValueException("공매도 잔고는 미국 종목만 볼 수 있습니다")
        val refresh = refreshIfDue(symbol)
        val summary =
            refresh.summary
                ?: throw MarketDataUnavailableException("공매도 잔고를 불러오지 못했습니다. 1분 뒤 다시 열어 주세요")
        return ShortInterestView(summary, isDelayed = !refresh.isSucceeded)
    }

    // 같은 종목의 수집은 한 번에 하나만 함.
    // 출처가 분당 5회라 동시에 들어온 요청은 앞선 수집을 기다렸다가 그 결과를 함께 씀
    private fun refreshIfDue(symbol: Symbol): Refresh =
        locks
            .computeIfAbsent(symbol) { ReentrantLock() }
            .withLock {
                val now = clock.instant()
                val last = refreshes[symbol]
                if (last != null && last.nextFetchAt.isAfter(now)) return last
                fetch(symbol, last?.summary).also { refreshes[symbol] = it }
            }

    // 다음 조회 시각은 수집이 끝난 때부터 셈.
    // 출처의 호출 대기로 수집이 길어지면 시작 시각 기준의 대기는 끝나기도 전에 지나가 버림
    private fun fetch(symbol: Symbol, known: ShortInterestSummary?): Refresh =
        try {
            val reports = source.recentReports(symbol, COMPARED_REPORTS)
            val summary = ShortInterestSummary.of(reports, source.freeFloat(symbol))
            Refresh(clock.instant().plus(FETCH_INTERVAL), summary, isSucceeded = true)
        } catch (e: MarketDataUnavailableException) {
            log.warn("{} 공매도 잔고를 새로 받지 못했다: {}", symbol, e.message)
            Refresh(clock.instant().plus(RETRY_AFTER_FAILURE), known, isSucceeded = false)
        }

    /**
     * 마지막 수집의 결과와 다음에 다시 받을 시각.
     * 실패했으면 전에 받은 요약을 그대로 들고 지연으로 남음.
     */
    private data class Refresh(
        val nextFetchAt: Instant,
        val summary: ShortInterestSummary?,
        val isSucceeded: Boolean,
    )

    companion object {
        // 가장 최근 보고와 그 직전 보고
        private const val COMPARED_REPORTS = 2
        // 공매도 잔고는 한 달에 두 번 나오므로 하루에 한 번이면 충분함
        private val FETCH_INTERVAL: Duration = Duration.ofHours(24)
        private val RETRY_AFTER_FAILURE: Duration = Duration.ofMinutes(1)
        private val log = LoggerFactory.getLogger(ShortInterestService::class.java)
    }
}
