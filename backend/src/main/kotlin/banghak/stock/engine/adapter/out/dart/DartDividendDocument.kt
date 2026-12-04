package banghak.stock.engine.adapter.out.dart

import banghak.stock.core.domain.market.DividendAmount
import banghak.stock.core.domain.market.DividendDecision
import banghak.stock.core.domain.market.DividendKind
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.port.DividendReceipt
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * 현금ㆍ현물배당결정 공시의 원문(거래소 서식의 HTML 표)에서 배당 내용을 읽음.
 * 원문은 머리에 euc-kr이라 적혀 있어도 2026년 서식은 UTF-8로, 2021년 서식은 EUC-KR로 옴(학습 테스트로 확인).
 * 줄의 번호와 이름이 서식마다 조금 달라(시가배당률·시가배당율, 승인기관·주주총회 개최여부) 이름의 핵심 낱말로 찾음.
 * 정정 공시는 정정 전후 표 뒤에 고친 서식이 다시 오므로 같은 이름의 줄이 여럿이면 마지막 줄을 씀.
 */
internal object DartDividendDocument {
    fun decisionOf(receipt: DividendReceipt, document: ByteArray): DividendDecision {
        val rows = rowsOf(textOf(document))
        val amountRow = rows.indexOfLast { it.isAmountOf(COMMON_SHARE) }
        return DividendDecision(
            receiptNo = receipt.receiptNo,
            receivedOn = receipt.receivedOn,
            kind = kindOf(rows.valueOf(KIND_LABEL)),
            recordDate = dateOf(rows.valueOf(RECORD_DATE_LABEL)),
            payableOn = dateOf(rows.valueOf(PAYABLE_LABEL)),
            commonPerShare = moneyOf(rows.getOrNull(amountRow)?.lastOrNull()),
            preferredPerShare = moneyOf(preferredCellOf(rows.getOrNull(amountRow + 1))),
        )
    }

    /** 원문을 읽지 못한 공시를 다시 받지 않도록 남기는 빈 결정. */
    fun unreadable(receipt: DividendReceipt) =
        DividendDecision(
            receipt.receiptNo,
            receipt.receivedOn,
            DividendKind.OTHER,
            null,
            null,
            null,
            null,
        )

    private fun textOf(document: ByteArray): String =
        try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(document))
                .toString()
        } catch (e: CharacterCodingException) {
            String(document, LEGACY_CHARSET)
        }

    private fun rowsOf(html: String): List<List<String>> =
        ROW.findAll(html)
            .map { row -> CELL.findAll(row.groupValues[1]).map(::cellText).toList() }
            .filter { it.isNotEmpty() }
            .toList()

    private fun cellText(cell: MatchResult): String =
        cell.groupValues[1].replace(TAG, "").replace("&nbsp;", " ").replace(WHITESPACE, " ").trim()

    // "3.
    // 1주당 배당금(원) | 보통주식 | 600" 줄
    private fun List<String>.isAmountOf(shareLabel: String): Boolean =
        size == AMOUNT_ROW_CELLS && first().contains(PER_SHARE_LABEL) && this[1] == shareLabel

    // 보통주식 줄 바로 아래의 "종류주식 | 600" 줄
    private fun preferredCellOf(row: List<String>?): String? =
        row?.takeIf { it.size == 2 && it.first() == PREFERRED_SHARE }?.last()

    private fun List<List<String>>.valueOf(label: String): String? = lastOrNull {
        it.size == 2 && it.first().contains(label)
    }
        ?.last()

    private fun kindOf(text: String?): DividendKind =
        when {
            text == null -> DividendKind.OTHER
            text.contains("결산") -> DividendKind.YEAR_END
            text.contains("분기") -> DividendKind.QUARTERLY
            text.contains("중간") -> DividendKind.INTERIM
            else -> DividendKind.OTHER
        }

    private fun dateOf(text: String?): LocalDate? =
        try {
            text?.takeIf { DATE.matches(it) }?.let(LocalDate::parse)
        } catch (e: DateTimeParseException) {
            null
        }

    // 금액 단위는 서식에 "(원)"으로 고정되어 있음
    private fun moneyOf(text: String?): DividendAmount? {
        val digits = text?.replace(",", "") ?: return null
        if (!NUMBER.matches(digits)) return null
        return DividendAmount(BigDecimal(digits), Currency.KRW)
    }

    private val LEGACY_CHARSET: Charset = Charset.forName("EUC-KR")
    private val ROW_OPTIONS = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    private val ROW = Regex("<tr[^>]*>(.*?)</tr>", ROW_OPTIONS)
    private val CELL = Regex("<t[dh][^>]*>(.*?)</t[dh]>", ROW_OPTIONS)
    private val TAG = Regex("<[^>]+>")
    private val WHITESPACE = Regex("\\s+")
    private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")
    private val NUMBER = Regex("\\d+(\\.\\d+)?")
    private const val AMOUNT_ROW_CELLS = 3
    private const val KIND_LABEL = "배당구분"
    private const val RECORD_DATE_LABEL = "배당기준일"
    private const val PAYABLE_LABEL = "배당금지급 예정일자"
    private const val PER_SHARE_LABEL = "1주당 배당금"
    private const val COMMON_SHARE = "보통주식"
    private const val PREFERRED_SHARE = "종류주식"
}
