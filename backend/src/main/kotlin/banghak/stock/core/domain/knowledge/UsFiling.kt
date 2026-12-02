package banghak.stock.core.domain.knowledge

import java.time.Instant
import java.time.LocalDate

/**
 * 미국 상장사가 SEC에 낸 서류 한 건.
 *
 * @param form 서식 이름(`8-K`, `10-Q`, `4` 등). 정정본은 끝에 `/A`가 붙음
 * @param items 8-K의 항목 번호(`2.02` 등). 다른 서식은 비어 있음
 * @param filedOn 제출일(미국 동부 날짜)
 * @param primaryDocument 접수 폴더 안의 대표 문서 경로. 없으면 빈 문자열
 */
data class UsFiling(
    val accessionNo: String,
    val form: String,
    val items: List<String>,
    val filedOn: LocalDate,
    val acceptedAt: Instant?,
    val primaryDocument: String,
) {
    /** 정정본 표시를 뗀 서식 이름. */
    val baseForm: String
        get() = form.removeSuffix(AMENDMENT_SUFFIX)

    val isAmendment: Boolean
        get() = form.endsWith(AMENDMENT_SUFFIX)

    /**
     * 서식 이름에 우리말 풀이를 붙인 제목.
     * 8-K는 항목의 뜻도 붙임.
     */
    val title: String
        get() {
            val label = FORM_LABELS[baseForm] ?: return baseForm
            val itemLabels = items.mapNotNull { ITEM_LABELS[it] }
            return if (itemLabels.isEmpty()) "$baseForm $label"
            else "$baseForm $label(${itemLabels.joinToString("·")})"
        }

    /** SEC 사이트에서 원문을 여는 주소. */
    fun urlOf(cik: String): String {
        val folder = "$ARCHIVES/${cik.trimStart('0')}/${accessionNo.replace("-", "")}/"
        return folder + primaryDocument
    }

    companion object {
        private const val AMENDMENT_SUFFIX = "/A"
        private const val ARCHIVES = "https://www.sec.gov/Archives/edgar/data"
        private val FORM_LABELS =
            mapOf(
                "8-K" to "수시 보고",
                "6-K" to "수시 보고(외국 발행사)",
                "10-K" to "연간 보고서",
                "10-Q" to "분기 보고서",
                "20-F" to "연간 보고서(외국 발행사)",
                "40-F" to "연간 보고서(캐나다 발행사)",
                "3" to "내부자 보유 신고",
                "4" to "내부자 매매 신고",
                "5" to "내부자 연간 신고",
                "144" to "제한 주식 매도 신고",
                "SC 13D" to "5% 이상 보유 신고",
                "SC 13G" to "5% 이상 보유 신고(약식)",
                "SCHEDULE 13D" to "5% 이상 보유 신고",
                "SCHEDULE 13G" to "5% 이상 보유 신고(약식)",
                "S-1" to "증권 신고서",
                "DEF 14A" to "주주총회 안내",
            )
        private val ITEM_LABELS =
            mapOf(
                "1.01" to "중요 계약",
                "1.03" to "파산·회생",
                "2.01" to "인수·처분 완료",
                "2.02" to "실적 발표",
                "3.01" to "상장 기준 미달 통지",
                "3.02" to "미등록 증권 발행",
                "5.02" to "임원·이사 변경",
                "8.01" to "기타 사건",
            )
    }
}
