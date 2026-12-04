package banghak.stock.engine.adapter.out.dart

import banghak.stock.core.domain.knowledge.DisclosureSection
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** 원문의 표를 어떻게 다룰지. */
internal enum class TablePolicy {
    /** 표를 모두 글로 품(수시공시는 표가 곧 내용임). */
    KEEP_ALL,

    /** 숫자가 대부분인 표는 뺌(정기보고서의 재무제표·주석). */
    DROP_NUMERIC,
}

/**
 * DART 공시 원문의 꼬리표를 걷어 글로 품.
 * 원문은 두 가지 모양으로 옴(학습 테스트로 확인): 금융감독원 서식은 `SECTION-1`로 절을 나눈 전용 XML, 거래소 수시공시는 표로 짠 HTML.
 * HTML은 닫는 꼬리표가 맞지 않는 곳이 있어 XML 해석기를 쓰지 않고 꼬리표를 글자로 다룸.
 * 문단 사이는 빈 줄, 표의 줄은 줄바꿈, 칸은 ` | `로 나눠 색인이 문단 단위로 자를 수 있게 함.
 */
internal object DartDocumentText {
    /**
     * 원문은 머리에 euc-kr이라 적혀 있어도 요즘 서식은 UTF-8로, 옛 서식은 EUC-KR로 옴.
     * UTF-8로 풀리지 않을 때만 EUC-KR로 읽음.
     */
    fun decode(document: ByteArray): String =
        try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(document))
                .toString()
        } catch (e: CharacterCodingException) {
            String(document, LEGACY_CHARSET)
        }

    /**
     * 절이 나뉘지 않은 원문은 제목 없는 절 하나로 돌려줌.
     * 글이 없는 절은 뺌.
     */
    fun sectionsOf(markup: String, tables: TablePolicy): List<DisclosureSection> {
        val visible = markup.replace(HIDDEN, "")
        val kept =
            if (tables == TablePolicy.DROP_NUMERIC) withoutNumericTables(visible) else visible
        val blocks = SECTION.findAll(kept).map { it.value }.toList().ifEmpty { listOf(kept) }
        return blocks.map(::sectionOf).filter { it.text.isNotBlank() }
    }

    // 절 제목은 머리에 따로 붙이므로 본문에서는 뺌
    private fun sectionOf(block: String): DisclosureSection {
        val title = TITLE.find(block) ?: return DisclosureSection("", textOf(block))
        return DisclosureSection(
            plain(title.groupValues[1]),
            textOf(block.removeRange(title.range)),
        )
    }

    private fun withoutNumericTables(markup: String): String =
        TABLE.replace(markup) { if (isNumeric(it.value)) "" else it.value }

    // 줄이 몇 안 되는 표는 날짜·수량이 섞인 설명 표라 그대로 둠
    private fun isNumeric(table: String): Boolean {
        if (ROW_END.findAll(table).count() < MIN_NUMERIC_ROWS) return false
        val cells =
            CELL.findAll(table).map { plain(it.groupValues[1]) }.filter { it.isNotEmpty() }.toList()
        if (cells.isEmpty()) return false
        return cells.count { NUMERIC.matches(it) } >= cells.size * NUMERIC_SHARE
    }

    // 원문의 줄바꿈은 서식을 맞춘 것일 뿐이라 먼저 없애고, 꼬리표가 말하는 경계에서만 줄을 바꿈
    private fun textOf(block: String): String =
        block
            .replace(SOURCE_BREAKS, " ")
            .replace(CELL_END, CELL_SEPARATOR)
            .replace(LINE_END, "\n")
            .replace(PARAGRAPH_END, "\n\n")
            .replace(TAG, " ")
            .let(::unescape)
            .lines()
            .map(::tidyLine)
            .joinToString("\n")
            .replace(BLANK_RUN, "\n\n")
            .trim()

    // 빈 칸만 이어진 줄은 칸 나눔 표시만 남으므로 지움
    private fun tidyLine(line: String): String =
        line.replace(SPACES, " ").replace(EMPTY_CELLS, " | ").trim().trim('|').trim()

    private fun plain(fragment: String): String =
        unescape(fragment.replace(TAG, " ")).replace(SPACES, " ").trim()

    private fun unescape(text: String): String =
        NUMERIC_ENTITY.replace(
            ENTITIES.entries.fold(text) { acc, (name, char) ->
                acc.replace(name, char)
            }
        ) { match ->
            match.groupValues[1].toIntOrNull()?.takeIf(Character::isValidCodePoint)?.let {
                String(Character.toChars(it))
            } ?: " "
        }

    private val LEGACY_CHARSET: Charset = Charset.forName("EUC-KR")
    private val SPAN = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    private val HIDDEN = Regex("<(style|script)\\b.*?</\\1>|<!--.*?-->", SPAN)
    private val SECTION = Regex("<SECTION-1\\b.*?</SECTION-1>", SPAN)
    private val TABLE = Regex("<TABLE\\b.*?</TABLE>", SPAN)
    private val TITLE = Regex("<TITLE\\b[^>]*>(.*?)</TITLE>", SPAN)
    private val CELL = Regex("<T[DHEU]\\b[^>]*>(.*?)</T[DHEU]>", SPAN)
    private val ROW_END = Regex("</TR>", RegexOption.IGNORE_CASE)
    private val CELL_END = Regex("</T[DHEU]>", RegexOption.IGNORE_CASE)
    private val LINE_END = Regex("</TR>|<BR\\s*/?>", RegexOption.IGNORE_CASE)
    private val PARAGRAPH_END =
        Regex(
            "</(P|TITLE|TABLE|DIV|H[1-6]|SECTION-[0-9])>|<PGBRK\\b[^>]*>",
            RegexOption.IGNORE_CASE,
        )
    private val TAG = Regex("<[^>]+>")
    private val SOURCE_BREAKS = Regex("[\\r\\n]+")
    private val SPACES = Regex("[ \\t\\u00A0\\u3000]+")
    private val EMPTY_CELLS = Regex("( ?\\| ?){2,}")
    private val BLANK_RUN = Regex("\\n{3,}")
    private val NUMERIC = Regex("[\\s\\-–()△▲,.\\d%]+")
    private val NUMERIC_ENTITY = Regex("&#(\\d+);")
    private val ENTITIES =
        mapOf(
            "&nbsp;" to " ",
            "&lt;" to "<",
            "&gt;" to ">",
            "&quot;" to "\"",
            "&apos;" to "'",
            "&amp;" to "&",
        )
    private const val CELL_SEPARATOR = " | "
    private const val MIN_NUMERIC_ROWS = 5
    private const val NUMERIC_SHARE = 0.6
}
