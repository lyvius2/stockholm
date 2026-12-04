package banghak.stock.core.domain.knowledge

import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class DisclosureBodyTest {
    private val sections =
        listOf(
            DisclosureSection("I. 회사의 개요", "회사 소개"),
            DisclosureSection("II. 사업의 내용", "반도체를 만든다"),
            DisclosureSection("III. 재무에 관한 사항", "재무 설명"),
            DisclosureSection("IV. 이사의 경영진단 및 분석의견", "수요가 늘었다"),
            DisclosureSection("XI. 그 밖에 투자자 보호를 위하여 필요한 사항", "소송이 있다"),
        )

    @Test
    @DisplayName("사업·반기·분기보고서는 정정 표시가 붙어도 정기보고서이고, 감사보고서와 수시공시는 아님")
    fun periodicReports() {
        assertThat(entry("사업보고서 (2025.12)").isPeriodicReport).isTrue()
        assertThat(entry("[기재정정]분기보고서 (2026.09)").isPeriodicReport).isTrue()
        assertThat(entry("반기보고서 (2026.06)").isPeriodicReport).isTrue()
        assertThat(entry("감사보고서제출").isPeriodicReport).isFalse()
        assertThat(entry("주요사항보고서(유상증자결정)").isPeriodicReport).isFalse()
    }

    @Test
    @DisplayName("정기보고서는 사업의 내용·경영진단·투자자 보호 절만 남기고, 수시공시는 그대로 둠")
    fun keepsJudgementSectionsOfPeriodicReports() {
        val body = DisclosureBody(sections)

        assertThat(body.focusedOn(entry("분기보고서 (2026.09)")).sections.map { it.title })
            .containsExactly(
                "II. 사업의 내용",
                "IV. 이사의 경영진단 및 분석의견",
                "XI. 그 밖에 투자자 보호를 위하여 필요한 사항",
            )
        assertThat(body.focusedOn(entry("주요사항보고서(유상증자결정)"))).isEqualTo(body)
    }

    @Test
    @DisplayName("정기보고서에서 남길 절의 제목을 하나도 찾지 못하면 전체를 그대로 둠")
    fun keepsAllWhenNoKnownSection() {
        val body = DisclosureBody(listOf(DisclosureSection("", "절이 나뉘지 않은 보고서")))

        assertThat(body.focusedOn(entry("사업보고서 (2025.12)"))).isEqualTo(body)
    }

    @Test
    @DisplayName("글은 절 제목을 머리에 붙여 빈 줄로 잇고, 제목 없는 절은 글만 넣으며 빈 절은 뺌")
    fun joinsSectionsWithTitles() {
        val body =
            DisclosureBody(
                listOf(
                    DisclosureSection("유상증자 결정", "신주 100주"),
                    DisclosureSection("", "제목 없는 절"),
                    DisclosureSection("빈 절", " "),
                )
            )

        assertThat(body.plainText()).isEqualTo("【유상증자 결정】\n\n신주 100주\n\n제목 없는 절")
        assertThat(body.isEmpty).isFalse()
        assertThat(DisclosureBody(listOf(DisclosureSection("빈 절", " "))).isEmpty).isTrue()
    }

    @Test
    @DisplayName("정확히 한도 길이면 그대로 두고, 한 글자라도 넘으면 한도 안의 마지막 문단 끝에서 잘라 줄였다고 밝힘")
    fun cutsAtParagraphWithinLimit() {
        val first = "가".repeat(DisclosureBody.MAX_CHARS - 12)
        val exact = DisclosureBody(listOf(DisclosureSection("", "$first\n\n${"나".repeat(10)}")))
        val over = DisclosureBody(listOf(DisclosureSection("", "$first\n\n${"나".repeat(11)}")))

        assertThat(exact.plainText()).hasSize(DisclosureBody.MAX_CHARS)
        assertThat(over.plainText()).isEqualTo("$first\n\n${DisclosureBody.TRUNCATED_NOTE}")
    }

    @Test
    @DisplayName("원문을 받는 분류는 악재·호재·재무·미분류이고, 지분 보고와 절차 안내는 받지 않음")
    fun collectedCategories() {
        assertThat(DisclosureBodyRule.COLLECTED)
            .containsExactlyInAnyOrder(
                DisclosureCategory.BAD,
                DisclosureCategory.GOOD,
                DisclosureCategory.FINANCIAL,
                DisclosureCategory.UNCLASSIFIED,
            )
    }

    private fun entry(reportName: String) =
        KrDisclosureEntry(
            "20261204000001",
            "00126380",
            "삼성전자",
            Symbol(Market.KR, "005930"),
            reportName,
            "삼성전자",
            LocalDate.of(2026, 12, 4),
            "",
        )
}
