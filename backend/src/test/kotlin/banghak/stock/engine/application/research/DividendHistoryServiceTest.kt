package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.knowledge.KrCorp
import banghak.stock.core.domain.market.DividendAmount
import banghak.stock.core.domain.market.DividendDecision
import banghak.stock.core.domain.market.DividendKind
import banghak.stock.core.domain.market.KrxEtfDaily
import banghak.stock.core.domain.market.KrxIndexDaily
import banghak.stock.core.domain.market.KrxStockDaily
import banghak.stock.core.domain.market.ListingBoard
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.domain.trading.Chart
import banghak.stock.core.domain.trading.ChartBar
import banghak.stock.core.domain.trading.ChartResolution
import banghak.stock.core.port.CorpDirectoryStorePort
import banghak.stock.core.port.DividendDisclosurePort
import banghak.stock.core.port.DividendReceipt
import banghak.stock.core.port.DividendReceiptPage
import banghak.stock.core.port.DividendReceiptQuery
import banghak.stock.core.port.DividendStorePort
import banghak.stock.core.port.KrxDailyStorePort
import banghak.stock.core.port.UsDividendPort
import banghak.stock.core.usecase.ChartQuery
import banghak.stock.core.usecase.LoadChartUseCase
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
    private val apple = Symbol(Market.US, "AAPL")
    private val usSource = ScriptedUsDividends()
    private val charts = ScriptedDailyChart()
    private val american = UsDividendHistory(usSource, charts, clock)
    private val service =
        DividendHistoryService(source, store, corps, master, closes, american, clock)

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
    @DisplayName("법인을 찾지 못한 국내 종목은 null이고 출처를 부르지 않음")
    fun unknownDomesticSymbol() {
        assertThat(service.history(Symbol(Market.KR, "000660"))).isNull()
        assertThat(source.receiptRequests).isEmpty()
    }

    @Test
    @DisplayName("미국 종목은 배당 자료를 받아 하루 동안 기억하고, 일봉을 쪽마다 거슬러 받아 그날 종가로 수익률을 계산함")
    fun americanDividendsWithDailyCloses() {
        usSource.decisions +=
            DividendDecision(
                receiptNo = "E1",
                receivedOn = LocalDate.of(2026, 10, 30),
                kind = DividendKind.QUARTERLY,
                recordDate = LocalDate.of(2026, 11, 10),
                payableOn = LocalDate.of(2026, 11, 13),
                commonPerShare = DividendAmount(BigDecimal("0.2625"), Currency.USD),
                preferredPerShare = null,
                exDate = LocalDate.of(2026, 11, 10),
            )
        // 일봉의 시각은 한국 시간 날짜로 매겨짐: 11/10 00:00 KST = 11/9 15:00Z
        charts.pages +=
            listOf(bar(apple, "2026-11-09T15:00:00Z", "210.00")) to
                Instant.parse("2025-01-01T00:00:00Z")
        charts.pages += emptyList<ChartBar>() to null

        val dividends = service.history(apple)!!
        clock.advance(Duration.ofHours(24).minusMillis(1))
        service.history(apple)

        val payment = dividends.history.payments.single()
        assertThat(payment.perShare.amount).isEqualByComparingTo("0.2625")
        assertThat(payment.exDate).isEqualTo(LocalDate.of(2026, 11, 10))
        // 0.2625 ÷ 210
        assertThat(payment.trailingYield).isEqualTo(Percent.ofRatio("0.00125"))
        assertThat(usSource.requests).containsExactly(apple)
        assertThat(charts.requests.take(2))
            .containsExactly(null, Instant.parse("2025-01-01T00:00:00Z"))
        assertThat(source.receiptRequests).isEmpty()

        clock.advance(Duration.ofMillis(1))
        service.history(apple)
        assertThat(usSource.requests).hasSize(2)
    }

    @Test
    @DisplayName("미국 종목의 일봉을 받지 못하면 수익률만 비워 답하고, 배당 자료를 받지 못하면 예외를 그대로 알림")
    fun americanFailures() {
        usSource.decisions +=
            DividendDecision(
                "E1",
                LocalDate.of(2026, 10, 30),
                DividendKind.QUARTERLY,
                LocalDate.of(2026, 11, 10),
                null,
                DividendAmount(BigDecimal("0.26"), Currency.USD),
                null,
            )
        charts.failure = MarketDataUnavailableException("토스에 연결할 수 없음")
        assertThat(service.history(apple)!!.history.payments.single().trailingYield).isNull()

        usSource.failure = MarketDataUnavailableException("Massive 호출 한도를 넘었습니다")
        clock.advance(Duration.ofHours(24))
        assertThatThrownBy { service.history(apple) }
            .isInstanceOf(MarketDataUnavailableException::class.java)
    }

    private fun bar(symbol: Symbol, openTime: String, close: String): ChartBar {
        val price = banghak.stock.core.domain.money.Money.of(close, Currency.USD)
        return ChartBar(
            symbol,
            ChartResolution.DAY,
            Instant.parse(openTime),
            price,
            price,
            price,
            price,
            banghak.stock.core.domain.trading.Quantity.of("1"),
        )
    }

    private class ScriptedUsDividends : UsDividendPort {
        val decisions = mutableListOf<DividendDecision>()
        val requests = mutableListOf<Symbol>()
        var failure: RuntimeException? = null

        override fun decisions(symbol: Symbol): List<DividendDecision> {
            requests += symbol
            failure?.let { throw it }
            return decisions
        }
    }

    private class ScriptedDailyChart : LoadChartUseCase {
        val pages = mutableListOf<Pair<List<ChartBar>, Instant?>>()
        val requests = mutableListOf<Instant?>()
        var failure: RuntimeException? = null

        override fun chart(query: ChartQuery): Chart {
            failure?.let { throw it }
            val (bars, nextBefore) =
                pages.getOrElse(requests.size) { emptyList<ChartBar>() to null }
            requests += query.before
            return Chart(bars, emptyMap(), emptyList(), nextBefore)
        }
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

    private fun krw(amount: String) = DividendAmount(BigDecimal(amount), Currency.KRW)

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
