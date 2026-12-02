package banghak.stock.core.domain.guardrail

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class DisclosureClassifierTest {
    @Test
    @DisplayName("악재 유형 열두 가지는 모두 악재로 분류됨")
    fun badPatterns() {
        val names =
            listOf(
                "유상증자결정",
                "전환사채권발행결정",
                "신주인수권부사채권발행결정",
                "교환사채권발행결정",
                "감자결정",
                "영업정지",
                "회생절차개시신청",
                "부도발생",
                "주권매매거래정지              (관리종목지정사유발생)",
                "기타시장안내(관리종목지정우려종목)",
                "상장폐지결정",
                "불성실공시법인지정",
                "소송등의제기ㆍ신청(경영권분쟁소송)",
            )

        assertThat(names.map(::categoryOf)).containsOnly(DisclosureCategory.BAD)
    }

    @Test
    @DisplayName("관리종목·상장폐지 사유가 풀렸다는 공시는 악재가 아니라 안내로 분류됨")
    fun reliefIsNotBad() {
        assertThat(categoryOf("기타시장안내              (관리종목 지정 사유해소)"))
            .isEqualTo(DisclosureCategory.NOTICE)
        assertThat(categoryOf("관리종목지정해제")).isEqualTo(DisclosureCategory.NOTICE)
        assertThat(categoryOf("상장폐지사유해소")).isEqualTo(DisclosureCategory.NOTICE)
    }

    @Test
    @DisplayName("호재·재무·안내 유형을 가르고, 가운뎃점 표기가 달라도 같은 유형으로 봄")
    fun otherCategories() {
        assertThat(
                listOf("자기주식취득결정", "현금ㆍ현물배당결정", "현금·현물배당결정", "무상증자결정", "단일판매ㆍ공급계약체결")
                    .map(::categoryOf)
            )
            .containsOnly(DisclosureCategory.GOOD)
        assertThat(
                listOf("사업보고서 (2025.12)", "반기보고서 (2026.06)", "분기보고서 (2026.09)", "감사보고서제출")
                    .map(::categoryOf)
            )
            .containsOnly(DisclosureCategory.FINANCIAL)
        assertThat(listOf("기업설명회(IR)개최(안내공시)", "기타경영사항(자율공시)", "조회공시요구(풍문또는보도)").map(::categoryOf))
            .containsOnly(DisclosureCategory.NOTICE)
        assertThat(categoryOf("대표이사변경              ")).isEqualTo(DisclosureCategory.UNCLASSIFIED)
    }

    @Test
    @DisplayName("정정 공시는 머리말을 떼고 원래 유형으로 분류하고, 정정 여부와 원래 이름을 알려 줌")
    fun correctionsKeepTheirCategory() {
        val correction = entry("[기재정정]유상증자결정")
        val attachment = entry("[첨부추가]사업보고서 (2025.12)")

        assertThat(DisclosureClassifier.classify(correction)).isEqualTo(DisclosureCategory.BAD)
        assertThat(correction.isCorrection).isTrue()
        assertThat(correction.baseName).isEqualTo("유상증자결정")
        assertThat(attachment.isCorrection).isFalse()
        assertThat(attachment.baseName).isEqualTo("사업보고서(2025.12)")
        assertThat(entry("유상증자결정").isCorrection).isFalse()
    }

    @Test
    @DisplayName("접수번호는 숫자 14자리여야 하고 보고서명은 비어 있을 수 없음")
    fun entryValidation() {
        assertThatThrownBy { entry("유상증자결정").copy(receiptNo = "2026120190089") }
            .isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy { entry("   ") }.isInstanceOf(InvalidValueException::class.java)
    }

    private fun categoryOf(reportName: String) = DisclosureClassifier.classify(entry(reportName))

    private fun entry(reportName: String) =
        KrDisclosureEntry(
            receiptNo = "20261201900898",
            corpCode = "00126380",
            corpName = "삼성전자",
            symbol = null,
            reportName = reportName,
            filerName = "삼성전자",
            receivedOn = LocalDate.of(2026, 12, 1),
            remark = "유",
        )
}
