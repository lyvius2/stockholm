package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.market.DividendDecision
import banghak.stock.core.domain.market.DividendLedger
import banghak.stock.core.domain.market.KrShareCodes
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.ShareClass
import banghak.stock.core.domain.market.StockDividends
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.CorpDirectoryStorePort
import banghak.stock.core.port.DividendDisclosurePort
import banghak.stock.core.port.DividendReceipt
import banghak.stock.core.port.DividendReceiptQuery
import banghak.stock.core.port.DividendStorePort
import banghak.stock.core.port.KrxDailyStorePort
import banghak.stock.core.port.StockMasterPort
import banghak.stock.core.usecase.BrowseDividendsUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 종목의 배당 이력을 서랍이 열릴 때 만들어 줌.
 * 아래는 국내 종목의 방식이고, 미국 종목은 [UsDividendHistory]가 만듦.
 * 배당 결정 공시를 법인마다 하루 한 번 찾아 처음 보는 공시의 원문만 읽어 저장하고, 이력은 저장된 결정과 일별 종가로 계산함.
 * 출처를 받지 못해도 저장된 결정이 있으면 그것으로 답하고, 받지 못한 것은 기억하지 않아 다음에 다시 시도함.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class DividendHistoryService(
    private val source: DividendDisclosurePort,
    private val store: DividendStorePort,
    private val corps: CorpDirectoryStorePort,
    private val master: StockMasterPort,
    private val closes: KrxDailyStorePort,
    private val american: UsDividendHistory,
    private val clock: Clock,
) : BrowseDividendsUseCase {
    private val checkedAt = ConcurrentHashMap<String, Instant>()
    private val locks = ConcurrentHashMap<String, ReentrantLock>()

    override fun history(symbol: Symbol): StockDividends? {
        // 미국 종목은 배당 자료의 출처와 종가가 달라 따로 만듦
        if (symbol.market == Market.US) return american.history(symbol)
        val shareClass = shareClassOf(symbol)
        val corpCode = corps.corpCodeOf(issuerOf(symbol, shareClass)) ?: return null
        val decisions = decisionsOf(corpCode)
        val today = clock.instant().atZone(SEOUL).toLocalDate()
        val ledger =
            DividendLedger(
                decisions,
                shareClass,
                closes.stockCloses(symbol.code, firstDayOf(today), today),
            )
        return StockDividends(
            symbol,
            ledger.historyAsOf(today),
            checkedAt[corpCode] ?: clock.instant(),
        )
    }

    // 같은 법인을 동시에 물으면 원문을 두 번 받게 되므로 법인마다 한 번에 하나만 받게 함.
    // 잠근 채 외부 호출을 하므로 가상 스레드가 고정되지 않게 synchronized 대신 ReentrantLock을 씀
    private fun decisionsOf(corpCode: String): List<DividendDecision> {
        val lock = locks.computeIfAbsent(corpCode) { ReentrantLock() }
        lock.lock()
        try {
            if (isDue(corpCode)) collect(corpCode)
            return store.decisionsOf(corpCode)
        } finally {
            lock.unlock()
        }
    }

    private fun isDue(corpCode: String): Boolean =
        checkedAt[corpCode]?.let { Duration.between(it, clock.instant()) >= KEEP } ?: true

    private fun collect(corpCode: String) {
        val known = store.decisionsOf(corpCode)
        val today = clock.instant().atZone(SEOUL).toLocalDate()
        try {
            // 이미 읽은 공시가 있으면 그 뒤에 나온 것만 찾음
            val from = known.maxOfOrNull { it.receivedOn } ?: firstDayOf(today)
            val knownNos = known.map { it.receiptNo }.toSet()
            receiptsOf(DividendReceiptQuery(corpCode, from, today))
                .filter { it.receiptNo !in knownNos }
                // 도중에 실패해도 다음에 마지막으로 읽은 접수일부터 이어 가도록 오래된 공시부터 읽음
                .sortedBy { it.receiptNo }
                .forEach { store.save(corpCode, source.decision(it), clock.instant()) }
            checkedAt[corpCode] = clock.instant()
        } catch (e: DomainException) {
            if (known.isEmpty()) throw e
            log.warn("배당 결정 공시를 받지 못해 저장된 결정으로 답한다: {}", e.message)
        }
    }

    private fun receiptsOf(query: DividendReceiptQuery): List<DividendReceipt> {
        val first = source.receiptPage(query, 1)
        val rest =
            (2..minOf(first.totalPages, MAX_PAGES)).flatMap {
                source.receiptPage(query, it).receipts
            }
        return first.receipts + rest
    }

    private fun shareClassOf(symbol: Symbol): ShareClass =
        if (master.find(symbol)?.isPreferred == true) ShareClass.PREFERRED else ShareClass.COMMON

    // 우선주는 공시를 내는 법인이 보통주와 같음
    private fun issuerOf(symbol: Symbol, shareClass: ShareClass): Symbol =
        when (shareClass) {
            ShareClass.COMMON -> symbol
            ShareClass.PREFERRED -> KrShareCodes.commonShareOf(symbol)
        }

    // 다섯 해 평균과 첫 해의 12개월 합을 계산하려면 여섯 해 전 1월부터 필요함
    private fun firstDayOf(today: LocalDate): LocalDate =
        LocalDate.of(today.year - HISTORY_YEARS, 1, 1)

    companion object {
        private val log = LoggerFactory.getLogger(DividendHistoryService::class.java)
        private val KEEP: Duration = Duration.ofHours(24)
        private val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
        private const val HISTORY_YEARS = 6
        // 공시가 많은 회사도 여섯 해의 거래소 공시가 이천 건을 넘지 않음(삼성전자 12년에 671건, 한 쪽 100건)
        private const val MAX_PAGES = 20
    }
}
