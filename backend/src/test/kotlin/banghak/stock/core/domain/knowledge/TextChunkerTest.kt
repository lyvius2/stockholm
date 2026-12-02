package banghak.stock.core.domain.knowledge

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class TextChunkerTest {
    private val limit = TextChunker.MAX_CHUNK_CHARS

    @Test
    @DisplayName("빈 본문은 조각이 없고, 짧은 본문은 한 조각임")
    fun emptyAndShort() {
        assertThat(TextChunker.chunk("  \n\n ")).isEmpty()
        assertThat(TextChunker.chunk("첫 문단.\n\n둘째 문단.")).containsExactly("첫 문단.\n둘째 문단.")
    }

    @Test
    @DisplayName("문단을 모으다 한도를 넘게 되면 문단 경계에서 새 조각을 시작함")
    fun splitsAtParagraphBoundary() {
        val first = "가".repeat(700)
        val second = "나".repeat(700)

        assertThat(TextChunker.chunk("$first\n\n$second")).containsExactly(first, second)
    }

    @Test
    @DisplayName("정확히 한도 길이인 문단은 한 조각이고, 한 글자 넘으면 둘로 나뉨")
    fun limitBoundary() {
        assertThat(TextChunker.chunk("가".repeat(limit))).hasSize(1)
        assertThat(TextChunker.chunk("가".repeat(limit + 1))).hasSize(2)
    }

    @Test
    @DisplayName("한도보다 긴 문단은 문장 끝에서 자르고, 어떤 조각도 한도를 넘지 않으며 글자를 잃지 않음")
    fun longParagraphCutsAtSentenceEnd() {
        val sentence = "삼성전자는 반도체 투자를 늘린다고 밝혔다."
        val paragraph = (1..120).joinToString(" ") { sentence }

        val chunks = TextChunker.chunk(paragraph)

        assertThat(chunks).hasSizeGreaterThan(1).allMatch { it.length <= limit }
        assertThat(chunks.dropLast(1)).allMatch { it.endsWith(".") }
        assertThat(chunks.joinToString(" ")).isEqualTo(paragraph)
    }
}
