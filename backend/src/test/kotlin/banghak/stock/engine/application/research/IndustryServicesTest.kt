package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.market.IndustryQuote
import banghak.stock.core.domain.market.ListingBoard
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.CorpIndustryPort
import banghak.stock.core.port.CorpIndustryStorePort
import banghak.stock.support.MutableClock
import banghak.stock.support.fakes.FakeStockCatalog
import banghak.stock.support.fakes.MemoryStockMaster
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class IndustryServicesTest {
    private val clock = MutableClock(Instant.parse("2026-12-03T00:00:00Z"))
    private val samsung = Symbol(Market.KR, "005930")
    private val samsungPreferred = Symbol(Market.KR, "005935")
    private val hynix = Symbol(Market.KR, "000660")
    private val store = MemoryIndustryStore()
    private val master = MemoryStockMaster()
    private val browser = IndustryBrowser(store, master, clock)

    @Test
    @DisplayName("업종 코드의 중분류로 산업군을 정해 기준일·직전 거래일·20거래일 전 값을 읽고, 한 시간 동안은 다시 읽지 않음")
    fun buildsBoardFromThreeDaysAndRemembers() {
        store.industries[samsung] = "264"
        store.days = (0L..25L).map { LocalDate.of(2026, 12, 2).minusDays(it) }
        store.quotes[LocalDate.of(2026, 12, 2)] =
            listOf(quote(samsung, "264", "110", "550"), quote(hynix, "261", "99", "300"))
        store.quotes[LocalDate.of(2026, 12, 1)] = listOf(quote(hynix, "261", "100", "303"))
        store.quotes[LocalDate.of(2026, 11, 12)] = listOf(quote(samsung, "264", "100", "500"))
        master.saveAll(
            listOf(FakeStockCatalog.profileOf(hynix, ListingBoard.KOSPI)),
            clock.instant(),
        )

        val view = browser.industry(samsung)!!
        clock.advance(Duration.ofMinutes(59))
        browser.industry(samsung)

        assertThat(view.standing.industry.code).isEqualTo("26")
        assertThat(view.standing.asOf).isEqualTo(LocalDate.of(2026, 12, 2))
        assertThat(view.standing.stockReturn?.ratio).isEqualByComparingTo("0.1")
        assertThat(view.peers.single().name).isEqualTo("종목000660")
        assertThat(view.peers.single().dayChange?.ratio).isEqualByComparingTo("-0.01")
        assertThat(store.quoteRequests)
            .containsExactly(
                "26" to LocalDate.of(2026, 12, 2),
                "26" to LocalDate.of(2026, 12, 1),
                "26" to LocalDate.of(2026, 11, 12),
            )

        clock.advance(Duration.ofMinutes(1))
        browser.industry(samsung)
        assertThat(store.quoteRequests).hasSize(6)
    }

    @Test
    @DisplayName("우선주는 보통주의 자리로 답하고, 미국 종목·업종을 모르는 종목·일별 시세가 없는 경우는 null")
    fun preferredAndUnknownCases() {
        assertThat(browser.industry(Symbol(Market.US, "AAPL"))).isNull()
        assertThat(browser.industry(hynix)).isNull()

        store.industries[samsung] = "264"
        assertThat(browser.industry(samsung)).isNull()

        store.days = listOf(LocalDate.of(2026, 12, 2))
        store.quotes[LocalDate.of(2026, 12, 2)] = listOf(quote(samsung, "264", "110", "550"))
        master.saveAll(
            listOf(
                FakeStockCatalog.profileOf(samsungPreferred, ListingBoard.KOSPI)
                    .copy(isCommonShare = false)
            ),
            clock.instant(),
        )

        val view = browser.industry(samsungPreferred)!!
        assertThat(view.symbol).isEqualTo(samsung)
        assertThat(view.standing.rank).isEqualTo(1)
        assertThat(view.standing.stockReturn).isNull()
    }

    @Test
    @DisplayName("업종 수집은 받지 않은 법인을 한 묶음 받아 저장하고, 도중에 받지 못하면 그때까지만 저장하며 키가 없으면 조용히 건너뜀")
    fun syncSavesUntilFailure() {
        store.pending += listOf("00000001", "00000002", "00000003")
        val source = ScriptedIndustrySource(mapOf("00000001" to "264", "00000002" to ""))
        val sync = CorpIndustrySync(source, store, clock)

        sync.syncMissing()

        assertThat(store.saved).containsExactly("00000001" to "264", "00000002" to "")
        assertThat(source.requests).containsExactly("00000001", "00000002", "00000003")

        source.failure = SecretMissingException("DART 키가 등록되어 있지 않습니다")
        sync.syncMissing()
        assertThat(store.saved).hasSize(2)

        store.pending.clear()
        sync.syncMissing()
        assertThat(source.requests).hasSize(4)
    }

    private fun quote(symbol: Symbol, industryCode: String, close: String, marketCap: String) =
        IndustryQuote(symbol, industryCode, BigDecimal(close), BigDecimal(marketCap))

    private class ScriptedIndustrySource(private val codes: Map<String, String>) :
        CorpIndustryPort {
        val requests = mutableListOf<String>()
        var failure: RuntimeException? = null

        override fun industryCodeOf(corpCode: String): String {
            requests += corpCode
            failure?.let { throw it }
            return codes[corpCode] ?: throw DisclosureUnavailableException("DART에 연결하지 못했습니다")
        }
    }

    private class MemoryIndustryStore : CorpIndustryStorePort {
        val industries = mutableMapOf<Symbol, String>()
        val quotes = mutableMapOf<LocalDate, List<IndustryQuote>>()
        val quoteRequests = mutableListOf<Pair<String, LocalDate>>()
        val pending = mutableListOf<String>()
        val saved = mutableListOf<Pair<String, String>>()
        var days: List<LocalDate> = emptyList()

        override fun corpsWithoutIndustry(limit: Int): List<String> =
            pending.filter { corp -> saved.none { it.first == corp } }.take(limit)

        override fun saveIndustry(corpCode: String, industryCode: String, at: Instant) {
            saved += corpCode to industryCode
        }

        override fun industryCodeOf(symbol: Symbol): String? = industries[symbol]

        override fun recentTradingDays(count: Int): List<LocalDate> = days.take(count)

        override fun quotesOf(divisionCode: String, day: LocalDate): List<IndustryQuote> {
            quoteRequests += divisionCode to day
            return quotes[day].orEmpty().filter { it.industryCode.startsWith(divisionCode) }
        }
    }
}
