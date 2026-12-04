package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.knowledge.BodyStatus
import banghak.stock.core.domain.knowledge.DisclosureBody
import banghak.stock.core.domain.knowledge.DisclosureBodyRule
import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.DisclosureSection
import banghak.stock.core.domain.knowledge.DocumentId
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.DisclosureDocumentPort
import banghak.stock.core.usecase.ReviseKnowledgeUseCase
import banghak.stock.support.MutableClock
import banghak.stock.support.fakes.MemoryDisclosureStore
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class DisclosureBodyCollectorTest {
    private val clock = MutableClock(Instant.parse("2026-12-04T01:00:00Z"))
    private val source = ScriptedDocuments()
    private val store = MemoryDisclosureStore()
    private val revised = linkedMapOf<DocumentId, String>()
    private val library =
        object : ReviseKnowledgeUseCase {
            override fun replaceText(id: DocumentId, text: String) {
                revised[id] = text
            }
        }
    private val collector = DisclosureBodyCollector(source, store, library, clock)

    @Test
    @DisplayName("원문을 받으면 접수일 줄 아래에 본문을 붙여 그 공시의 지식 문서에 채우고 받았다고 적음")
    fun fillsDocumentText() {
        save("20261204000001", "주요사항보고서(유상증자결정)", DisclosureCategory.BAD)
        source.bodies["20261204000001"] = body("유상증자 결정" to "신주 100주")

        collector.collect()

        assertThat(revised)
            .containsExactly(
                org.assertj.core.api.Assertions.entry(
                    DocumentId("dart_20261204000001"),
                    "공시 접수일 2026-12-04, 제출인 삼성전자\n\n【유상증자 결정】\n\n신주 100주",
                )
            )
        assertThat(statusesOf("20261204000001")).containsExactly(BodyStatus.DONE)
        collector.collect()
        assertThat(source.requested).containsExactly("20261204000001")
    }

    @Test
    @DisplayName("악재·호재·재무·미분류만 받고, 지분 보고·절차 안내와 비상장 법인의 공시는 받지 않으며 최근 접수부터 받음")
    fun collectsOnlyRuledCategoriesNewestFirst() {
        save("20261204000001", "주요사항보고서(유상증자결정)", DisclosureCategory.BAD)
        save("20261204000002", "주식소각결정", DisclosureCategory.GOOD)
        save("20261204000003", "분기보고서 (2026.09)", DisclosureCategory.FINANCIAL)
        save("20261204000004", "대표이사변경", DisclosureCategory.UNCLASSIFIED)
        save("20261204000005", "주식등의대량보유상황보고서(일반)", DisclosureCategory.OWNERSHIP)
        save("20261204000006", "주주총회소집공고", DisclosureCategory.NOTICE)
        save("20261204000007", "주식소각결정", DisclosureCategory.GOOD, symbol = null)

        collector.collect()

        assertThat(source.requested)
            .containsExactly("20261204000004", "20261204000003", "20261204000002", "20261204000001")
    }

    @Test
    @DisplayName("정기보고서는 판단에 쓰는 절만 채움")
    fun focusesPeriodicReports() {
        save("20261204000003", "분기보고서 (2026.09)", DisclosureCategory.FINANCIAL)
        source.bodies["20261204000003"] = body("I. 회사의 개요" to "회사 소개", "II. 사업의 내용" to "반도체를 만든다")

        collector.collect()

        assertThat(revised.values.single()).contains("반도체를 만든다").doesNotContain("회사 소개")
    }

    @Test
    @DisplayName("출처에 원문이 없거나 읽을 글이 없으면 문서를 건드리지 않고 없다고 적어 다시 받지 않음")
    fun marksMissing() {
        save("20261204000001", "주식소각결정", DisclosureCategory.GOOD)
        save("20261204000002", "주식소각결정", DisclosureCategory.GOOD)
        source.bodies["20261204000002"] = body("" to " ")

        collector.collect()
        collector.collect()

        assertThat(revised).isEmpty()
        assertThat(statusesOf("20261204000001")).containsExactly(BodyStatus.MISSING)
        assertThat(statusesOf("20261204000002")).containsExactly(BodyStatus.MISSING)
        assertThat(source.requested).hasSize(2)
    }

    @Test
    @DisplayName("받지 못하면 그 공시에 실패를 적고 이번 실행을 멈추며, 정확히 한 시간 뒤에는 아직 다시 받지 않고 그보다 지나면 다시 받음")
    fun stopsOnFailureAndRetriesAfterAnHour() {
        save("20261204000001", "주식소각결정", DisclosureCategory.GOOD)
        save("20261204000002", "주식소각결정", DisclosureCategory.GOOD)
        source.failing += "20261204000002"

        collector.collect()
        assertThat(source.requested).containsExactly("20261204000002")
        assertThat(statusesOf("20261204000002")).containsExactly(BodyStatus.FAILED)

        source.failing.clear()
        source.bodies["20261204000002"] = body("" to "소각 100주")
        clock.advance(Duration.ofHours(1))
        collector.collect()
        assertThat(source.requested).containsExactly("20261204000002", "20261204000001")

        clock.advance(Duration.ofSeconds(1))
        collector.collect()
        assertThat(statusesOf("20261204000002")).containsExactly(BodyStatus.FAILED, BodyStatus.DONE)
    }

    @Test
    @DisplayName("다섯 번 실패한 공시는 더 받지 않음")
    fun givesUpAfterMaxAttempts() {
        save("20261204000001", "주식소각결정", DisclosureCategory.GOOD)
        source.failing += "20261204000001"

        repeat(DisclosureBodyRule.MAX_ATTEMPTS + 2) {
            collector.collect()
            clock.advance(Duration.ofHours(2))
        }

        assertThat(statusesOf("20261204000001")).hasSize(DisclosureBodyRule.MAX_ATTEMPTS)
    }

    @Test
    @DisplayName("DART 키가 없으면 아무것도 적지 않고 조용히 끝냄")
    fun skipsQuietlyWithoutKey() {
        save("20261204000001", "주식소각결정", DisclosureCategory.GOOD)
        source.isKeyMissing = true

        collector.collect()

        assertThat(store.bodyRecords).isEmpty()
        assertThat(revised).isEmpty()
    }

    private fun statusesOf(receiptNo: String) =
        store.bodyRecords[receiptNo].orEmpty().map { it.first }

    private fun body(vararg sections: Pair<String, String>) =
        DisclosureBody(sections.map { DisclosureSection(it.first, it.second) })

    private fun save(
        receiptNo: String,
        reportName: String,
        category: DisclosureCategory,
        symbol: Symbol? = Symbol(Market.KR, "005930"),
    ) {
        store.save(
            KrDisclosure(
                KrDisclosureEntry(
                    receiptNo,
                    "00126380",
                    "삼성전자",
                    symbol,
                    reportName,
                    "삼성전자",
                    LocalDate.of(2026, 12, 4),
                    "",
                ),
                category,
                clock.instant(),
            )
        )
    }

    private class ScriptedDocuments : DisclosureDocumentPort {
        val bodies = mutableMapOf<String, DisclosureBody>()
        val failing = mutableSetOf<String>()
        val requested = mutableListOf<String>()
        var isKeyMissing = false

        override fun body(entry: KrDisclosureEntry): DisclosureBody? {
            if (isKeyMissing) throw SecretMissingException("DART 키가 등록되어 있지 않습니다")
            requested += entry.receiptNo
            if (entry.receiptNo in failing) throw DisclosureUnavailableException("DART에 연결하지 못했습니다")
            return bodies[entry.receiptNo]
        }
    }
}
