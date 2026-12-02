package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import banghak.stock.core.domain.knowledge.UsCompany
import banghak.stock.core.domain.knowledge.UsFiling
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.UsCompanyDirectoryStorePort
import banghak.stock.core.port.UsFilingPort
import banghak.stock.support.MutableClock
import banghak.stock.support.fakes.MemoryDisclosureStore
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class DisclosureBrowserTest {
    private val clock = MutableClock(Instant.parse("2026-12-03T00:00:00Z"))
    private val samsung = Symbol(Market.KR, "005930")
    private val hynix = Symbol(Market.KR, "000660")
    private val nvidia = Symbol(Market.US, "NVDA")
    private val store = MemoryDisclosureStore()
    private val asked = mutableListOf<String>()
    private var filings: () -> List<UsFiling> = { emptyList() }
    private val usFilings =
        object : UsFilingPort {
            override fun recent(cik: String): List<UsFiling> {
                asked += cik
                return filings()
            }
        }
    private val usCompanies =
        object : UsCompanyDirectoryStorePort {
            override fun replace(companies: List<UsCompany>, at: Instant) = Unit

            override fun cikOf(symbol: Symbol): String? = "0001045810".takeIf { symbol == nvidia }

            override fun lastSyncedAt(): Instant? = null
        }
    private val browser = DisclosureBrowser(store, usFilings, usCompanies, clock)

    @Test
    @DisplayName("국내 종목은 그 종목의 저장된 공시만 최근 접수순으로 건수만큼 돌려주고 SEC를 부르지 않음")
    fun domesticFromStore() {
        save("20261201000001", "유상증자결정", samsung)
        save("20261201000002", "분기보고서", hynix)
        save("20261202000003", "주식소각결정", samsung)
        save("20261202000004", "기타경영사항", samsung)

        val items = browser.recent(samsung, 2)

        assertThat(items.map { it.id }).containsExactly("20261202000004", "20261202000003")
        assertThat(items.first().firstSeenAt).isEqualTo(seenAt)
        assertThat(items.first().acceptedAt).isNull()
        assertThat(items.first().url).endsWith("rcpNo=20261202000004")
        assertThat(browser.recent(samsung, 0)).hasSize(1)
        assertThat(asked).isEmpty()
    }

    @Test
    @DisplayName("고쳐진 국내 공시에는 그것을 직접 고친 정정본이 붙고, 정정의 정정은 앞선 정정본에 붙음")
    fun attachesDirectCorrection() {
        save("20261201000001", "유상증자결정", samsung)
        save("20261202000002", "[기재정정]유상증자결정", samsung, supersedes = "20261201000001")
        save("20261203000003", "[기재정정]유상증자결정", samsung, supersedes = "20261202000002")

        val items = browser.recent(samsung, 10).associateBy { it.id }

        assertThat(items.getValue("20261201000001").correctedBy?.id).isEqualTo("20261202000002")
        assertThat(items.getValue("20261202000002").correctedBy?.id).isEqualTo("20261203000003")
        assertThat(items.getValue("20261203000003").correctedBy).isNull()
        assertThat(items.getValue("20261202000002").isCorrection).isTrue()
    }

    @Test
    @DisplayName("미국 종목은 회사 번호로 SEC 서류를 받아 분류·제목·접수 시각·원문 주소를 붙이고, 10분 동안 다시 받지 않음")
    fun americanOnDemandAndRemembered() {
        filings = {
            listOf(
                filing("0001045810-26-000101", "8-K", listOf("2.02", "9.01")),
                filing("0001045810-26-000100", "4", emptyList()),
                filing("0001045810-26-000099", "10-Q/A", emptyList()),
            )
        }

        val items = browser.recent(nvidia, 2)
        clock.advance(Duration.ofMinutes(10).minusMillis(1))
        browser.recent(nvidia, 10)

        assertThat(asked).containsExactly("0001045810")
        assertThat(items.map { it.category })
            .containsExactly(DisclosureCategory.FINANCIAL, DisclosureCategory.OWNERSHIP)
        assertThat(items.first().title).isEqualTo("8-K 수시 보고(실적 발표)")
        assertThat(items.first().firstSeenAt).isNull()
        assertThat(items.first().acceptedAt).isEqualTo(Instant.parse("2026-12-02T21:05:00Z"))
        assertThat(items.first().url)
            .isEqualTo("https://www.sec.gov/Archives/edgar/data/1045810/000104581026000101/doc.htm")
        assertThat(browser.recent(nvidia, 10).last().isCorrection).isTrue()

        clock.advance(Duration.ofMillis(1))
        browser.recent(nvidia, 10)
        assertThat(asked).hasSize(2)
    }

    @Test
    @DisplayName("회사 번호를 모르는 미국 종목은 묻지 않고 빈 목록이며, 받지 못한 것은 기억하지 않아 다음에 다시 물음")
    fun americanUnknownAndFailure() {
        assertThat(browser.recent(Symbol(Market.US, "SPY"), 10)).isEmpty()
        assertThat(asked).isEmpty()

        filings = { throw DisclosureUnavailableException("SEC 장애") }
        assertThatThrownBy { browser.recent(nvidia, 10) }
            .isInstanceOf(DisclosureUnavailableException::class.java)
        filings = { listOf(filing("0001045810-26-000101", "8-K", emptyList())) }
        assertThat(browser.recent(nvidia, 10)).hasSize(1)
        assertThat(asked).hasSize(2)
    }

    private fun filing(accessionNo: String, form: String, items: List<String>) =
        UsFiling(
            accessionNo,
            form,
            items,
            LocalDate.of(2026, 12, 2),
            Instant.parse("2026-12-02T21:05:00Z"),
            "doc.htm",
        )

    private fun save(
        receiptNo: String,
        reportName: String,
        symbol: Symbol,
        supersedes: String? = null,
    ) {
        val entry =
            KrDisclosureEntry(
                receiptNo = receiptNo,
                corpCode = "00126380",
                corpName = "회사",
                symbol = symbol,
                reportName = reportName,
                filerName = "회사",
                receivedOn = LocalDate.parse("2026-12-" + receiptNo.substring(6, 8)),
                remark = "",
            )
        store.save(KrDisclosure(entry, DisclosureCategory.UNCLASSIFIED, seenAt, supersedes))
    }

    companion object {
        private val seenAt = Instant.parse("2026-12-02T01:00:00Z")
    }
}
