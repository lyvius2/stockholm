package banghak.stock.core.domain.knowledge

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.market.Symbol
import java.time.Instant
import java.time.LocalDate

/**
 * 공시의 성격.
 * 악재는 자동 매수 제외의 근거가 됨.
 * 지분은 임원·주요주주·대량보유자의 보유 변동 보고로, 수급을 읽는 근거임.
 */
enum class DisclosureCategory {
    BAD,
    GOOD,
    FINANCIAL,
    OWNERSHIP,
    NOTICE,
    UNCLASSIFIED,
}

/**
 * 공시 목록 한 줄(DART 공시검색의 한 건).
 * DART는 접수 시각을 주지 않고 날짜만 주므로, 언제 알 수 있었는지는 우리가 처음 본 시각으로 따로 기록함.
 *
 * @param receiptNo 접수번호. 공시의 식별자임
 * @param symbol 상장 종목이면 그 종목. 비상장 법인의 공시는 null
 * @param reportName DART가 준 보고서명 그대로(공백 채움 포함)
 */
data class KrDisclosureEntry(
    val receiptNo: String,
    val corpCode: String,
    val corpName: String,
    val symbol: Symbol?,
    val reportName: String,
    val filerName: String,
    val receivedOn: LocalDate,
    val remark: String,
) {
    init {
        if (!RECEIPT_NO.matches(receiptNo))
            throw InvalidValueException("접수번호 형식이 아닙니다: '$receiptNo'")
        if (reportName.isBlank()) throw InvalidValueException("보고서명이 비어 있습니다")
    }

    /**
     * 공백 채움을 없앤 보고서명.
     * 분류와 정정 판별은 이 값으로 함.
     */
    val normalizedName: String
        get() = reportName.replace(WHITESPACE, "")

    /** `[기재정정]`처럼 머리말에 정정이 들어 있으면 이전 공시를 고친 것임. */
    val isCorrection: Boolean
        get() = LEADING_TAGS.find(normalizedName)?.value.orEmpty().contains(CORRECTION)

    /**
     * 머리말(`[기재정정]`·`[첨부추가]` 등)을 뗀 보고서명.
     * 정정본과 원본을 잇는 기준임.
     */
    val baseName: String
        get() = normalizedName.replace(LEADING_TAGS, "")

    /**
     * 사업보고서·반기보고서·분기보고서면 true.
     * 수백 쪽짜리 문서라 원문을 색인할 때 필요한 절만 고름.
     */
    val isPeriodicReport: Boolean
        get() = PERIODIC_REPORTS.any { baseName.startsWith(it) }

    companion object {
        private val PERIODIC_REPORTS = listOf("사업보고서", "반기보고서", "분기보고서")
        private val RECEIPT_NO = Regex("\\d{14}")
        private val WHITESPACE = Regex("\\s+")
        private val LEADING_TAGS = Regex("^(\\[[^\\]]*])+")
        private const val CORRECTION = "정정"
    }
}

/**
 * 분류와 최초 수집 시각이 붙은 공시.
 *
 * @param supersedes 이 공시가 정정하는 이전 공시의 접수번호
 */
data class KrDisclosure(
    val entry: KrDisclosureEntry,
    val category: DisclosureCategory,
    val firstSeenAt: Instant,
    val supersedes: String? = null,
) {
    companion object {
        /**
         * 공시를 지식 저장소에 등록할 때의 문서 식별자.
         * 접수번호에서 정해지므로 다시 등록해도 같음.
         */
        fun documentIdOf(receiptNo: String): DocumentId = DocumentId("dart_$receiptNo")

        /**
         * 지식 문서 본문의 첫 줄.
         * 원문을 받기 전에는 이 줄이 본문의 전부임.
         */
        fun summaryLineOf(entry: KrDisclosureEntry): String =
            "공시 접수일 ${entry.receivedOn}, 제출인 ${entry.filerName}"

        /** DART 공시 뷰어에서 원문을 여는 주소. */
        fun viewerUrlOf(receiptNo: String): String = VIEWER_URL + receiptNo

        private const val VIEWER_URL = "https://dart.fss.or.kr/dsaf001/main.do?rcpNo="
    }
}
