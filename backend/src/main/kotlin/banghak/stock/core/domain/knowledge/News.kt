package banghak.stock.core.domain.knowledge

import banghak.stock.core.domain.error.InvalidValueException
import java.security.MessageDigest
import java.time.Instant
import java.util.HexFormat

/**
 * 뉴스를 받아 오는 곳 하나.
 *
 * @param source 문서의 출처 표시. 출처 단위로 문서를 지울 때의 기준임
 * @param name 사람이 읽는 이름
 */
data class NewsFeed(val source: String, val name: String, val url: String) {
    init {
        if (source.isBlank() || url.isBlank()) throw InvalidValueException("뉴스 피드의 출처와 주소가 비어 있습니다")
    }
}

/**
 * 뉴스 기사 한 건의 제목·요약·링크·발행 시각.
 * 본문 전문은 싣지 않음.
 */
data class NewsArticle(
    val title: String,
    val summary: String,
    val url: String,
    val publishedAt: Instant,
) {
    init {
        if (title.isBlank()) throw InvalidValueException("기사 제목이 비어 있습니다")
        if (!url.startsWith("http://") && !url.startsWith("https://"))
            throw InvalidValueException("기사 링크가 웹 주소가 아닙니다")
    }

    /** 같은 링크의 기사는 언제 다시 받아도 같은 식별자를 가짐. */
    fun documentId(): DocumentId =
        DocumentId(
            ID_PREFIX +
                HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(url.toByteArray()))
                    .take(ID_HEX_CHARS)
        )

    companion object {
        private const val ID_PREFIX = "news_"
        private const val ID_HEX_CHARS = 40
    }
}

/**
 * 한 종목의 뉴스 목록.
 *
 * @param isDelayed 방금 새 기사를 받으려다 실패해 전에 모아 둔 것만 담았으면 true
 */
data class SymbolNews(val hits: List<KnowledgeHit>, val isDelayed: Boolean)
