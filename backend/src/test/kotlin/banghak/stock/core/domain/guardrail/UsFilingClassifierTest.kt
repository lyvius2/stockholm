package banghak.stock.core.domain.guardrail

import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.UsFiling
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class UsFilingClassifierTest {
    @Test
    @DisplayName("8-K는 항목으로 가름: 상장 기준 미달·미등록 증권 발행·파산은 악재, 실적 발표는 재무, 그 밖은 안내")
    fun currentReportsByItem() {
        assertThat(listOf("3.01", "3.02", "1.03").map { categoryOf("8-K", it, "9.01") })
            .containsOnly(DisclosureCategory.BAD)
        assertThat(categoryOf("8-K", "2.02", "9.01")).isEqualTo(DisclosureCategory.FINANCIAL)
        // 악재 항목이 실적 발표와 함께 있으면 악재가 먼저임
        assertThat(categoryOf("8-K", "2.02", "3.02")).isEqualTo(DisclosureCategory.BAD)
        assertThat(categoryOf("8-K", "5.02")).isEqualTo(DisclosureCategory.NOTICE)
        assertThat(categoryOf("8-K")).isEqualTo(DisclosureCategory.NOTICE)
    }

    @Test
    @DisplayName("정기 보고서는 재무, 내부자·대량 보유 신고는 지분, 발행·주총 서류는 안내, 모르는 서식은 미분류이고 정정본도 같은 분류임")
    fun otherForms() {
        assertThat(listOf("10-K", "10-Q", "20-F", "40-F", "10-K/A").map { categoryOf(it) })
            .containsOnly(DisclosureCategory.FINANCIAL)
        assertThat(listOf("3", "4", "5", "144", "SC 13D", "SC 13G/A").map { categoryOf(it) })
            .containsOnly(DisclosureCategory.OWNERSHIP)
        assertThat(listOf("6-K", "S-1", "424B2", "DEF 14A").map { categoryOf(it) })
            .containsOnly(DisclosureCategory.NOTICE)
        assertThat(categoryOf("CORRESP")).isEqualTo(DisclosureCategory.UNCLASSIFIED)
    }

    @Test
    @DisplayName("제목은 서식에 우리말 풀이를 붙이고 8-K는 아는 항목의 뜻을 붙이며, 원문 주소는 회사 번호의 앞 0과 접수번호의 줄표를 뗌")
    fun titleAndUrl() {
        val earnings = filing("8-K", "2.02", "9.01")

        assertThat(earnings.title).isEqualTo("8-K 수시 보고(실적 발표)")
        assertThat(filing("8-K", "9.01").title).isEqualTo("8-K 수시 보고")
        assertThat(filing("10-Q/A").title).isEqualTo("10-Q 분기 보고서")
        assertThat(filing("10-Q/A").isAmendment).isTrue()
        assertThat(filing("CORRESP").title).isEqualTo("CORRESP")
        assertThat(earnings.urlOf("0001045810"))
            .isEqualTo("https://www.sec.gov/Archives/edgar/data/1045810/000104581026000101/doc.htm")
    }

    private fun categoryOf(form: String, vararg items: String) =
        UsFilingClassifier.classify(filing(form, *items))

    private fun filing(form: String, vararg items: String) =
        UsFiling(
            "0001045810-26-000101",
            form,
            items.toList(),
            LocalDate.of(2026, 12, 2),
            null,
            "doc.htm",
        )
}
