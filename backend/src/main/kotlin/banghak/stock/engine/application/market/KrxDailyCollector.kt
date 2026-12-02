package banghak.stock.engine.application.market

import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.market.KrxBoard
import banghak.stock.core.domain.market.KrxIndexFamily
import banghak.stock.core.port.KrxDailyPort
import banghak.stock.core.port.KrxDailyStorePort
import banghak.stock.core.usecase.BackfillKrxDailyUseCase
import banghak.stock.core.usecase.CollectKrxDailyUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 한국거래소 일별 확정치를 하루 단위로 받아 저장함.
 * 어제까지의 최근 평일 중 주식 시세가 없는 날을 오래된 날부터 받음.
 * 거래소는 휴장일과 아직 자료를 열지 않은 날에 똑같이 빈 응답을 주므로, 빈 날은 얼마 뒤 다시 물어봄.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class KrxDailyCollector(
    private val source: KrxDailyPort,
    private val store: KrxDailyStorePort,
    private val clock: Clock,
) : CollectKrxDailyUseCase, BackfillKrxDailyUseCase {
    // 최근 수집과 과거 적재가 다른 스레드에서 함께 쓰는 기록임
    private val emptyCheckedAt = ConcurrentHashMap<LocalDate, Instant>()

    override fun collectMissing() {
        val yesterday = clock.instant().atZone(SEOUL).toLocalDate().minusDays(1)
        val from = yesterday.minusDays(LOOKBACK_DAYS - 1)
        val collected = store.collectedDays(from, yesterday)
        try {
            weekdays(from, yesterday)
                .filter { it !in collected && isDue(it) }
                .forEach(::collectOrSkip)
        } catch (e: SecretMissingException) {
            // 최초 구동 마법사에서 KRX 키를 넣기 전에는 조용히 건너뜀
        }
    }

    override fun backfill(from: LocalDate) {
        val yesterday = clock.instant().atZone(SEOUL).toLocalDate().minusDays(1)
        val pending = weekdays(from, yesterday) - store.collectedDays(from, yesterday)
        log.info("KRX 과거 적재를 시작한다({}부터, 받을 평일 {}일)", from, pending.size)
        var failures = 0
        for ((index, day) in pending.withIndex()) {
            try {
                collect(day)
                failures = 0
            } catch (e: SecretMissingException) {
                log.warn("KRX 키가 없어 과거 적재를 멈춘다")
                return
            } catch (e: MarketDataUnavailableException) {
                failures++
                log.warn("KRX {} 일별 시세를 받지 못했다: {}", day, e.message)
                if (failures >= MAX_BACKFILL_FAILURES) {
                    log.warn("KRX를 연달아 {}번 받지 못해 과거 적재를 멈춘다. 다시 시작하면 {}부터 이어 간다", failures, day)
                    return
                }
            }
            if ((index + 1) % BACKFILL_PROGRESS_EVERY == 0)
                log.info("KRX 과거 적재 진행: {}일 중 {}일을 물었다(지금 {})", pending.size, index + 1, day)
        }
        log.info("KRX 과거 적재를 마쳤다({}부터 {}까지)", from, yesterday)
    }

    // 한 날을 받지 못해도 그 뒤의 날은 계속 받음.
    // 받지 못한 날은 다음 실행에서 다시 시도함
    private fun collectOrSkip(day: LocalDate) {
        try {
            collect(day)
        } catch (e: MarketDataUnavailableException) {
            log.warn("KRX {} 일별 시세를 받지 못했다: {}", day, e.message)
        }
    }

    // 여섯 응답이 모두 차 있을 때만 그날을 받은 것으로 침.
    // 하나라도 비어 있으면(거래소가 일부만 열었거나 휴장) 아무것도 저장하지 않고 나중에 처음부터 다시 받음.
    // 주식 시세를 마지막에 저장해, 저장 도중에 멈춘 날도 받지 않은 날로 남게 함
    private fun collect(day: LocalDate) {
        val now = clock.instant()
        val stocksByBoard = KrxBoard.entries.map { source.stocks(it, day) }
        if (stocksByBoard.any { it.isEmpty() }) {
            emptyCheckedAt[day] = now
            return
        }
        val indexesByFamily = KrxIndexFamily.entries.map { source.indexes(it, day) }
        val etfs = source.etfs(day)
        if (etfs.isEmpty() || indexesByFamily.any { it.isEmpty() }) {
            emptyCheckedAt[day] = now
            return
        }
        store.saveIndexes(indexesByFamily.flatten(), now)
        store.saveEtfs(etfs, now)
        store.saveStocks(stocksByBoard.flatten(), now)
        emptyCheckedAt.remove(day)
        log.info("KRX {} 일별 시세를 저장했다(종목 {}개)", day, stocksByBoard.sumOf { it.size })
    }

    private fun isDue(day: LocalDate): Boolean {
        val checkedAt = emptyCheckedAt[day] ?: return true
        return Duration.between(checkedAt, clock.instant()) >= EMPTY_RETRY_INTERVAL
    }

    private fun weekdays(from: LocalDate, to: LocalDate): List<LocalDate> =
        generateSequence(from) { it.plusDays(1) }
            .takeWhile { !it.isAfter(to) }
            .filter { it.dayOfWeek !in WEEKEND }
            .toList()

    companion object {
        // 며칠 꺼 두었다 켜도 빠진 날을 채우되, 긴 과거 적재는 따로 실행할 일이라 열흘만 돌아봄
        private const val LOOKBACK_DAYS = 10L

        // 서킷이 열리면 호출마다 바로 실패하므로 몇 번 연달아 실패하면 더 묻지 않음
        private const val MAX_BACKFILL_FAILURES = 5
        private const val BACKFILL_PROGRESS_EVERY = 100

        // 전일 자료가 열리는 시각을 정확히 몰라, 비어 있던 날은 여섯 시간 뒤에 다시 물어봄
        private val EMPTY_RETRY_INTERVAL: Duration = Duration.ofHours(6)
        private val WEEKEND = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        private val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
        private val log = LoggerFactory.getLogger(KrxDailyCollector::class.java)
    }
}
