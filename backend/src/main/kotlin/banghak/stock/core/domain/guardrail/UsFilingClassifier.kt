package banghak.stock.core.domain.guardrail

import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.UsFiling

/**
 * 서식과 8-K 항목으로 미국 제출 서류의 성격을 가르는 규칙 표.
 * 국내 공시와 마찬가지로 LLM에 맡기지 않고 코드로 고정함.
 */
object UsFilingClassifier {
    fun classify(filing: UsFiling): DisclosureCategory {
        val form = filing.baseForm
        return when {
            // 상장 기준 미달·미등록 증권 발행(증자)·파산은 주주에게 불리한 사건임
            form == CURRENT_REPORT && filing.items.any { it in BAD_ITEMS } -> DisclosureCategory.BAD
            form == CURRENT_REPORT && EARNINGS_ITEM in filing.items -> DisclosureCategory.FINANCIAL
            form in PERIODIC -> DisclosureCategory.FINANCIAL
            form in OWNERSHIP -> DisclosureCategory.OWNERSHIP
            form in NOTICE || form.startsWith(PROSPECTUS_PREFIX) -> DisclosureCategory.NOTICE
            else -> DisclosureCategory.UNCLASSIFIED
        }
    }

    private const val CURRENT_REPORT = "8-K"
    private const val EARNINGS_ITEM = "2.02"
    private const val PROSPECTUS_PREFIX = "424B"
    private val BAD_ITEMS = setOf("1.03", "3.01", "3.02")
    private val PERIODIC = setOf("10-K", "10-Q", "20-F", "40-F")
    private val OWNERSHIP =
        setOf("3", "4", "5", "144", "SC 13D", "SC 13G", "SCHEDULE 13D", "SCHEDULE 13G")
    private val NOTICE = setOf(CURRENT_REPORT, "6-K", "S-1", "DEF 14A")
}
