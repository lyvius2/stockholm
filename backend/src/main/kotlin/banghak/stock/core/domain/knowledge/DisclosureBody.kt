package banghak.stock.core.domain.knowledge

/**
 * 공시 원문의 한 절.
 *
 * @param title 절의 제목. 제목이 없는 서식(거래소 수시공시)은 빈 문자열임
 * @param text 꼬리표를 걷어 낸 글. 문단 사이는 빈 줄로, 표의 줄은 줄바꿈으로 나뉨
 */
data class DisclosureSection(val title: String, val text: String)

/**
 * 공시 원문에서 읽어 낸 본문.
 * 숫자(재무제표의 값)는 구조화 자료로 따로 다루므로 여기에는 글로 읽을 내용만 둠.
 */
data class DisclosureBody(val sections: List<DisclosureSection>) {
    val isEmpty: Boolean
        get() = sections.all { it.text.isBlank() }

    /**
     * [entry]가 정기보고서(사업·반기·분기)면 판단에 쓰는 절만 남김.
     * 정기보고서는 수백 쪽이라 사업의 내용, 경영진단, 투자자 보호(우발부채·제재·작성기준일 뒤의 일)만 색인함.
     * 그런 절이 하나도 없으면(서식이 달라 제목을 못 찾음) 전체를 그대로 둠.
     */
    fun focusedOn(entry: KrDisclosureEntry): DisclosureBody {
        if (!entry.isPeriodicReport) return this
        val kept = sections.filter { section ->
            KEPT_IN_PERIODIC.any { it in section.compactTitle }
        }
        return if (kept.isEmpty()) this else DisclosureBody(kept)
    }

    /**
     * 절 제목을 머리에 붙여 한 편의 글로 이음.
     * [MAX_CHARS]를 넘으면 그 안의 마지막 문단 끝에서 자르고 줄였다고 밝힘.
     */
    fun plainText(): String {
        val whole =
            sections
                .filter { it.text.isNotBlank() }
                .joinToString(PARAGRAPH_BREAK) { section ->
                    if (section.title.isBlank()) section.text
                    else "【${section.title}】$PARAGRAPH_BREAK${section.text}"
                }
        if (whole.length <= MAX_CHARS) return whole
        val window = whole.substring(0, MAX_CHARS)
        val cut = window.lastIndexOf(PARAGRAPH_BREAK).takeIf { it > 0 } ?: MAX_CHARS
        return window.substring(0, cut) + PARAGRAPH_BREAK + TRUNCATED_NOTE
    }

    private val DisclosureSection.compactTitle: String
        get() = title.replace(WHITESPACE, "")

    companion object {
        /**
         * 한 공시에서 색인하는 글자 수의 한도.
         * 조각 50개쯤이며 그 뒤는 원문 링크로 읽음.
         */
        const val MAX_CHARS = 60_000
        const val TRUNCATED_NOTE = "(뒤는 줄였습니다. 전체는 원문에서 볼 수 있습니다.)"
        private const val PARAGRAPH_BREAK = "\n\n"
        private val KEPT_IN_PERIODIC = listOf("사업의내용", "경영진단", "투자자보호")
        private val WHITESPACE = Regex("\\s+")
    }
}

/** 공시 원문을 받아 본 결과. */
enum class BodyStatus {
    /** 본문을 지식 문서에 채움. */
    DONE,

    /**
     * 출처에 원문 파일이 없거나 읽을 글이 없음.
     * 다시 받지 않음.
     */
    MISSING,

    /**
     * 받지 못함.
     * 시간을 두고 다시 받음.
     */
    FAILED,
}

/**
 * 어느 공시의 원문을 받을지와 실패한 것을 언제까지 다시 받을지의 규칙.
 * 지분 보고와 절차 안내(주주총회 소집, 증권 발행 서류)는 건수만 많고 글로 읽을 재료가 적어 제목만 둠.
 */
object DisclosureBodyRule {
    val COLLECTED: Set<DisclosureCategory> =
        setOf(
            DisclosureCategory.BAD,
            DisclosureCategory.GOOD,
            DisclosureCategory.FINANCIAL,
            DisclosureCategory.UNCLASSIFIED,
        )

    /** 이만큼 실패하면 그 공시의 원문은 더 받지 않음. */
    const val MAX_ATTEMPTS = 5
}
