package banghak.stock.core.domain.knowledge

/**
 * 긴 본문을 색인 단위의 조각으로 나눔.
 * 문단 경계를 지키며 [MAX_CHUNK_CHARS]를 넘지 않게 모으고, 한 문단이 그보다 길면 문장 끝에서 자름.
 * 조각이 어느 문서의 것인지 잃지 않게 색인할 때는 조각마다 문서 제목을 머리말로 붙일 것.
 */
object TextChunker {
    const val MAX_CHUNK_CHARS = 1_200

    /** 빈 본문이면 빈 목록을 돌려줌. */
    fun chunk(text: String): List<String> {
        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        paragraphs(text).flatMap(::fitToLimit).forEach { piece ->
            if (current.isNotEmpty() && current.length + piece.length + 1 > MAX_CHUNK_CHARS) {
                chunks += current.toString()
                current.clear()
            }
            if (current.isNotEmpty()) current.append('\n')
            current.append(piece)
        }
        if (current.isNotEmpty()) chunks += current.toString()
        return chunks
    }

    private fun paragraphs(text: String): List<String> =
        text.split(PARAGRAPH_BREAK).map { it.trim() }.filter { it.isNotEmpty() }

    private fun fitToLimit(paragraph: String): List<String> {
        if (paragraph.length <= MAX_CHUNK_CHARS) return listOf(paragraph)
        val pieces = mutableListOf<String>()
        var rest = paragraph
        while (rest.length > MAX_CHUNK_CHARS) {
            val cut = cutPoint(rest)
            pieces += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) pieces += rest
        return pieces
    }

    // 한도 안의 마지막 문장 끝에서 자르고, 문장 끝이 없으면 한도에서 자름
    private fun cutPoint(text: String): Int {
        val window = text.substring(0, MAX_CHUNK_CHARS)
        val sentenceEnd = window.indexOfLast { it in SENTENCE_ENDS }
        return if (sentenceEnd >= MIN_CUT) sentenceEnd + 1 else MAX_CHUNK_CHARS
    }

    private val PARAGRAPH_BREAK = Regex("\\n\\s*\\n|\\r\\n\\s*\\r\\n")
    private const val SENTENCE_ENDS = ".!?。\n"

    // 너무 앞에서 잘라 조각이 잘게 부서지지 않게 한도의 절반 뒤에서만 문장 끝을 찾음
    private const val MIN_CUT = MAX_CHUNK_CHARS / 2
}
