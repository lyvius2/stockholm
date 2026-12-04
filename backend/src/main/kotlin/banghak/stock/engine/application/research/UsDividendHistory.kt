package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.market.DividendDecision
import banghak.stock.core.domain.market.DividendLedger
import banghak.stock.core.domain.market.ShareClass
import banghak.stock.core.domain.market.StockDividends
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.trading.ChartResolution
import banghak.stock.core.port.UsDividendPort
import banghak.stock.core.usecase.ChartQuery
import banghak.stock.core.usecase.LoadChartUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.math.BigDecimal
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.NavigableMap
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component

/**
 * 미국 종목의 배당 이력.
 * 배당 내역은 출처(Massive)에서 받아 하루 동안 기억하고 저장하지는 않음(출처의 저장 조건을 확인하지 못함).
 * 수익률의 종가는 차트의 일봉(수정주가)을 쓰며, 일봉을 받지 못하면 수익률만 비워 답함.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class UsDividendHistory(
    private val source: UsDividendPort,
    private val charts: LoadChartUseCase,
    private val clock: Clock,
) {
    private val remembered = ConcurrentHashMap<Symbol, Remembered>()

    fun history(symbol: Symbol): StockDividends {
        val now = clock.instant()
        val known =
            remembered[symbol]?.takeIf { Duration.between(it.at, now) < KEEP }
                ?: Remembered(source.decisions(symbol), now).also { remembered[symbol] = it }
        val today = now.atZone(NEW_YORK).toLocalDate()
        val ledger = DividendLedger(known.decisions, ShareClass.COMMON, closesOf(symbol))
        return StockDividends(symbol, ledger.historyAsOf(today), known.at)
    }

    // 최근 여섯 해쯤의 일봉을 쪽마다 거슬러 받음(차트가 이미 받아 둔 봉은 저장소에서 옴)
    private fun closesOf(symbol: Symbol): NavigableMap<LocalDate, BigDecimal> {
        val closes = TreeMap<LocalDate, BigDecimal>()
        var before: Instant? = null
        try {
            repeat(DAILY_PAGES) {
                val chart = charts.chart(ChartQuery(symbol, ChartResolution.DAY, before, PAGE_BARS))
                chart.bars.forEach {
                    closes[it.openTime.atZone(BAR_ZONE).toLocalDate()] = it.close.amount
                }
                before = chart.nextBefore ?: return closes
            }
        } catch (e: MarketDataUnavailableException) {
            log.warn("배당 수익률에 쓸 일봉을 받지 못해 받은 데까지만 쓴다: {}", e.message)
        }
        return closes
    }

    private class Remembered(val decisions: List<DividendDecision>, val at: Instant)

    companion object {
        private val log = LoggerFactory.getLogger(UsDividendHistory::class.java)
        private val KEEP: Duration = Duration.ofHours(24)
        private val NEW_YORK: ZoneId = ZoneId.of("America/New_York")
        // 일봉의 시각은 시장과 상관없이 한국 시간 날짜로 매겨짐
        private val BAR_ZONE: ZoneId = ZoneId.of("Asia/Seoul")
        private const val PAGE_BARS = ChartQuery.MAX_BARS
        // 500봉씩 세 쪽이면 거래일 여섯 해쯤
        private const val DAILY_PAGES = 3
    }
}
