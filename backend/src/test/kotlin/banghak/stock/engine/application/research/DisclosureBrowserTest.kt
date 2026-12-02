package banghak.stock.engine.application.research

import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.support.fakes.MemoryDisclosureStore
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class DisclosureBrowserTest {
    private val samsung = Symbol(Market.KR, "005930")
    private val hynix = Symbol(Market.KR, "000660")
    private val store = MemoryDisclosureStore()
    private val browser = DisclosureBrowser(store)

    @Test
    @DisplayName("그 종목의 공시만 최근 접수순으로 건수만큼 돌려줌")
    fun recentOfStockOnly() {
        save("20261201000001", "유상증자결정", samsung)
        save("20261201000002", "분기보고서", hynix)
        save("20261202000003", "주식소각결정", samsung)
        save("20261202000004", "기타경영사항", samsung)

        assertThat(receiptNos(browser.recent(samsung, 2).map { it.disclosure }))
            .containsExactly("20261202000004", "20261202000003")
        assertThat(browser.recent(samsung, 0)).hasSize(1)
    }

    @Test
    @DisplayName("고쳐진 공시에는 그것을 직접 고친 정정본이 붙고, 정정의 정정은 앞선 정정본에 붙음")
    fun attachesDirectCorrection() {
        save("20261201000001", "유상증자결정", samsung)
        save("20261202000002", "[기재정정]유상증자결정", samsung, supersedes = "20261201000001")
        save("20261203000003", "[기재정정]유상증자결정", samsung, supersedes = "20261202000002")

        val listings = browser.recent(samsung, 10).associateBy { it.disclosure.entry.receiptNo }

        assertThat(listings.getValue("20261201000001").correctedBy?.receiptNo)
            .isEqualTo("20261202000002")
        assertThat(listings.getValue("20261202000002").correctedBy?.receiptNo)
            .isEqualTo("20261203000003")
        assertThat(listings.getValue("20261203000003").correctedBy).isNull()
    }

    @Test
    @DisplayName("공시를 모으지 않는 미국 종목은 저장소를 읽지 않고 빈 목록을 돌려줌")
    fun usStocksHaveNoDisclosures() {
        save("20261201000001", "유상증자결정", Symbol(Market.KR, "A12345"))

        assertThat(browser.recent(Symbol(Market.US, "A12345"), 10)).isEmpty()
    }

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

    private fun receiptNos(disclosures: List<KrDisclosure>) = disclosures.map { it.entry.receiptNo }

    companion object {
        private val seenAt = Instant.parse("2026-12-02T01:00:00Z")
    }
}
