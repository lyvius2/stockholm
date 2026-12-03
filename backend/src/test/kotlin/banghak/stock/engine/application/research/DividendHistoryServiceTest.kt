package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.knowledge.KrCorp
import banghak.stock.core.domain.market.DividendDecision
import banghak.stock.core.domain.market.DividendKind
import banghak.stock.core.domain.market.KrxEtfDaily
import banghak.stock.core.domain.market.KrxIndexDaily
import banghak.stock.core.domain.market.KrxStockDaily
import banghak.stock.core.domain.market.ListingBoard
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.port.CorpDirectoryStorePort
import banghak.stock.core.port.DividendDisclosurePort
import banghak.stock.core.port.DividendReceipt
import banghak.stock.core.port.DividendReceiptPage
import banghak.stock.core.port.DividendReceiptQuery
import banghak.stock.core.port.DividendStorePort
import banghak.stock.core.port.KrxDailyStorePort
import banghak.stock.support.MutableClock
import banghak.stock.support.fakes.FakeStockCatalog
import banghak.stock.support.fakes.MemoryStockMaster
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.NavigableMap
import java.util.TreeMap
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class DividendHistoryServiceTest {
    // 한국 시간 2026-12-03 09:00
    private val clock = MutableClock(Instant.parse("2026-12-03T00:00:00Z"))
    private val today = LocalDate.of(2026, 12, 3)
    private val samsung = Symbol(Market.KR, "005930")
    private val samsungPreferred = Symbol(Market.KR, "005935")
    private val source = ScriptedDividendSource()
    private val store = MemoryDividendStore()
    private val master = MemoryStockMaster()
    private val closes = MemoryCloses()
    private val corps =
        object : CorpDirectoryStorePort {
            override fun replace(corps: List<KrCorp>, at: Instant) = Unit

            override fun corpCodeOf(symbol: Symbol): String? = CORP.takeIf { symbol == samsung }

            override fun lastSyncedAt(): Instant? = null
        }
    private val service = DividendHistoryService(source, store, corps, master, closes, clock)

    @Test
    @DisplayName("처음에는 여섯 해 전 1월부터 오늘까지의 공시를 찾아 원문을 읽어 저장하고, 그날 종가로 수익률을 계산함")
    fun collectsSixYearsAndComputesYield() {
        source.available += decision("20260129800001", LocalDate.of(2025, 12, 31), "500")
        closes.rows[samsung.code to LocalDate.of(2025, 12, 30)] = BigDecimal("50000")

        val dividends = service.history(samsung)!!

        assertThat(source.receiptRequests)
            .containsExactly(Triple(CORP, LocalDate.of(2020, 1, 1), today))
        assertThat(store.saved[CORP]!!.map { it.receiptNo }).containsExactly("20260129800001")
        assertThat(dividends.history.payments.single().trailingYield)
            .isEqualTo(Percent.ofRatio("0.01"))
        assertThat(dividends.checkedAt).isEqualTo(clock.instant())
        assertThat(closes.requests)
            .containsExactly(Triple("005930", LocalDate.of(2020, 1, 1), today))
    }

    @Test
    @DisplayName("하루 동안은 다시 찾지 않고, 하루가 지나면 마지막으로 읽은 공시의 접수일부터 찾아 처음 보는 원문만 읽음")
    fun refreshesDailyFromLastKnownReceipt() {
        source.available += decision("20260129800001", LocalDate.of(2025, 12, 31), "500")
        service.history(samsung)
        clock.advance(Duration.ofHours(24).minusMillis(1))
        service.history(samsung)
        assertThat(source.receiptRequests).hasSize(1)

        source.available += decision("20260730800001", LocalDate.of(2026, 6, 30), "100")
        clock.advance(Duration.ofMillis(1))
        val dividends = service.history(samsung)!!

        assertThat(source.receiptRequests.last().second).isEqualTo(LocalDate.of(2026, 1, 29))
        assertThat(source.documentRequests).containsExactly("20260129800001", "20260730800001")
        assertThat(dividends.history.payments).hasSize(2)
    }

    @Test
    @DisplayName("원문은 오래된 공시부터 읽어, 도중에 실패해도 다음에 마지막으로 읽은 접수일부터 이어 감")
    fun readsOldestDocumentFirst() {
        source.available += decision("20260730800001", LocalDate.of(2026, 6, 30), "100")
        source.available += decision("20260129800001", LocalDate.of(2025, 12, 31), "500")

        service.history(samsung)

        assertThat(source.documentRequests).containsExactly("20260129800001", "20260730800001")
    }

    @Test
    @DisplayName("출처를 받지 못하면 저장된 결정으로 답하고 다음에 다시 시도하며, 저장된 것도 없으면 예외를 그대로 알림")
    fun fallsBackToStoredDecisions() {
        source.failure = DisclosureUnavailableException("DART에 연결하지 못했습니다")
        assertThatThrownBy { service.history(samsung) }
            .isInstanceOf(DisclosureUnavailableException::class.java)

        store.save(
            CORP,
            decision("20260129800001", LocalDate.of(2025, 12, 31), "500"),
            clock.instant(),
        )
        assertThat(service.history(samsung)!!.history.payments).hasSize(1)
        assertThat(service.history(samsung)!!.history.payments).hasSize(1)
        assertThat(source.receiptRequests).hasSize(3)
    }

    @Test
    @DisplayName("우선주는 보통주의 법인으로 공시를 찾아 종류주식 배당금으로 계산함")
    fun preferredShareUsesCommonIssuer() {
        master.saveAll(
            listOf(
                FakeStockCatalog.profileOf(samsungPreferred, ListingBoard.KOSPI)
                    .copy(isCommonShare = false)
            ),
            clock.instant(),
        )
        source.available +=
            decision("20260129800001", LocalDate.of(2025, 12, 31), "500")
                .copy(preferredPerShare = krw("550"))

        val dividends = service.history(samsungPreferred)!!

        assertThat(dividends.history.payments.single().perShare).isEqualTo(krw("550"))
        assertThat(closes.requests.single().first).isEqualTo("005935")
    }

    @Test
    @DisplayName("미국 종목과 법인을 찾지 못한 종목은 null이고 출처를 부르지 않음")
    fun unsupportedSymbols() {
        assertThat(service.history(Symbol(Market.US, "AAPL"))).isNull()
        assertThat(service.history(Symbol(Market.KR, "000660"))).isNull()
        assertThat(source.receiptRequests).isEmpty()
    }

    private fun decision(receiptNo: String, recordDate: LocalDate, perShare: String) =
        DividendDecision(
            receiptNo = receiptNo,
            receivedOn =
                LocalDate.parse(
                    receiptNo.take(8),
                    java.time.format.DateTimeFormatter.BASIC_ISO_DATE,
                ),
            kind = DividendKind.YEAR_END,
            recordDate = recordDate,
            payableOn = null,
            commonPerShare = krw(perShare),
            preferredPerShare = null,
        )

    private fun krw(amount: String) = Money.of(amount, Currency.KRW)

    private class ScriptedDividendSource : DividendDisclosurePort {
        val available = mutableListOf<DividendDecision>()
        val receiptRequests = mutableListOf<Triple<String, LocalDate, LocalDate>>()
        val documentRequests = mutableListOf<String>()
        var failure: RuntimeException? = null

        // 공시를 한 쪽에 하나씩 실어 쪽 넘김을 확인함
        override fun receiptPage(query: DividendReceiptQuery, page: Int): DividendReceiptPage {
            if (page == 1) receiptRequests += Triple(query.corpCode, query.from, query.to)
            failure?.let { throw it }
            val matched =
                available
                    .filter {
                        !it.receivedOn.isBefore(query.from) && !it.receivedOn.isAfter(query.to)
                    }
                    .map { DividendReceipt(it.receiptNo, it.receivedOn) }
            return DividendReceiptPage(listOfNotNull(matched.getOrNull(page - 1)), matched.size)
        }

        override fun decision(receipt: DividendReceipt): DividendDecision {
            documentRequests += receipt.receiptNo
            return available.first { it.receiptNo == receipt.receiptNo }
        }
    }

    private class MemoryDividendStore : DividendStorePort {
        val saved = mutableMapOf<String, MutableList<DividendDecision>>()

        override fun decisionsOf(corpCode: String): List<DividendDecision> =
            saved[corpCode].orEmpty()

        override fun save(corpCode: String, decision: DividendDecision, at: Instant) {
            saved.getOrPut(corpCode) { mutableListOf() } += decision
        }
    }

    private class MemoryCloses : KrxDailyStorePort {
        val rows = mutableMapOf<Pair<String, LocalDate>, BigDecimal>()
        val requests = mutableListOf<Triple<String, LocalDate, LocalDate>>()

        override fun stockCloses(
            code: String,
            from: LocalDate,
            to: LocalDate,
        ): NavigableMap<LocalDate, BigDecimal> {
            requests += Triple(code, from, to)
            return rows
                .filterKeys {
                    it.first == code && !it.second.isBefore(from) && !it.second.isAfter(to)
                }
                .mapKeysTo(TreeMap()) { it.key.second }
        }

        override fun saveStocks(rows: List<KrxStockDaily>, at: Instant) = Unit

        override fun saveEtfs(rows: List<KrxEtfDaily>, at: Instant) = Unit

        override fun saveIndexes(rows: List<KrxIndexDaily>, at: Instant) = Unit

        override fun collectedDays(from: LocalDate, to: LocalDate): Set<LocalDate> = emptySet()
    }

    companion object {
        private const val CORP = "00126380"
    }
}
