package banghak.stock.core.domain.guardrail

import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.KrDisclosureEntry

/**
 * 보고서명으로 공시의 성격을 가르는 규칙 표.
 * 악재 판정이 자동 매수 제외로 이어지므로 LLM에 맡기지 않고 코드로 고정함.
 * 새 유형은 이 표에 더하고 테스트를 함께 고칠 것.
 */
object DisclosureClassifier {
    fun classify(entry: KrDisclosureEntry): DisclosureCategory {
        val name = entry.baseName.replace(MIDDLE_DOTS, "")
        return when {
            // 관리종목·상장폐지 사유가 풀렸다는 공시는 같은 낱말을 품고 있어도 악재가 아님
            BAD.any { it in name } && RELIEF.none { it in name } -> DisclosureCategory.BAD
            GOOD.any { it in name } -> DisclosureCategory.GOOD
            FINANCIAL.any { it in name } -> DisclosureCategory.FINANCIAL
            OWNERSHIP.any { it in name } -> DisclosureCategory.OWNERSHIP
            NOTICE.any { it in name } || RELIEF.any { it in name } -> DisclosureCategory.NOTICE
            else -> DisclosureCategory.UNCLASSIFIED
        }
    }

    // DART는 관리종목 지정을 단독 보고서명으로 내지 않고 `주권매매거래정지(관리종목지정사유발생)`처럼 다른 이름에 섞어 냄
    private val BAD =
        listOf(
            "유상증자결정",
            "전환사채권발행결정",
            "신주인수권부사채권발행결정",
            "교환사채권발행결정",
            "감자결정",
            "영업정지",
            "회생절차개시신청",
            "부도발생",
            "관리종목",
            "상장폐지",
            "불성실공시법인지정",
            "소송등의제기",
            "채무보증결정",
            "특수관계인으로부터자금차입",
        )
    private val RELIEF = listOf("해소", "해제")
    private val GOOD = listOf("자기주식취득결정", "현금현물배당결정", "무상증자결정", "단일판매공급계약체결", "주식소각결정")
    private val FINANCIAL = listOf("사업보고서", "반기보고서", "분기보고서", "감사보고서")
    private val OWNERSHIP = listOf("특정증권등소유상황보고서", "주식등의대량보유상황보고서", "최대주주등소유주식변동신고서")

    // 증권 발행 서류와 주주총회·주주명부 절차는 건수는 많지만 그 자체로 주가 재료가 아님
    private val NOTICE =
        listOf(
            "기업설명회(IR)개최",
            "기타경영사항",
            "조회공시",
            "투자설명서",
            "일괄신고",
            "증권발행실적보고서",
            "주주명부폐쇄",
            "주주총회소집",
        )

    // 보고서명의 가운뎃점은 `ㆍ`·`·`·`・`가 섞여 오므로 없애고 비교함
    private val MIDDLE_DOTS = Regex("[ㆍ·・]")
}
