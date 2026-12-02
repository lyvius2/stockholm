package banghak.stock.engine.adapter.out.rss

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.error.NewsUnavailableException
import banghak.stock.core.domain.knowledge.NewsArticle
import java.io.ByteArrayInputStream
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamException
import javax.xml.stream.XMLStreamReader

/**
 * RSS 2.0 문서에서 기사 목록을 읽음.
 * 피드는 믿을 수 없는 입력이므로 DTD와 외부 엔티티를 끄고 읽음.
 * 발행 시각 표기가 피드마다 달라(`+0900`·`+09:00`·`GMT`, 날짜 한 자리) 너그럽게 해석하고, 해석할 수 없는 기사는 뺌.
 */
object RssParser {
    /** @throws NewsUnavailableException XML로 읽을 수 없으면 발생함 */
    fun parse(content: ByteArray): List<NewsArticle> =
        try {
            val reader = FACTORY.createXMLStreamReader(ByteArrayInputStream(content))
            try {
                articlesOf(reader)
            } finally {
                reader.close()
            }
        } catch (e: XMLStreamException) {
            throw NewsUnavailableException("뉴스 피드를 읽지 못했습니다(XML 형식이 아닙니다)", e)
        }

    private fun articlesOf(reader: XMLStreamReader): List<NewsArticle> {
        val articles = mutableListOf<NewsArticle>()
        while (reader.hasNext()) {
            if (reader.next() == XMLStreamConstants.START_ELEMENT && reader.localName == ITEM)
                articleOf(fieldsOf(reader))?.let { articles += it }
        }
        return articles
    }

    // <item> 바로 아래의 요소만 읽고, 더 깊은 요소(media:content 등)는 건너뜀
    private fun fieldsOf(reader: XMLStreamReader): Map<String, String> {
        val fields = mutableMapOf<String, String>()
        while (reader.hasNext()) {
            when (reader.next()) {
                XMLStreamConstants.START_ELEMENT -> {
                    val name = reader.localName
                    val text = textOf(reader)
                    if (name in WANTED && reader.prefix.isNullOrEmpty())
                        fields.putIfAbsent(name, text)
                }
                XMLStreamConstants.END_ELEMENT -> if (reader.localName == ITEM) return fields
            }
        }
        return fields
    }

    // 요소가 끝날 때까지의 글자를 모음.
    // 안쪽 요소의 글자도 함께 모이지만 태그는 버려짐
    private fun textOf(reader: XMLStreamReader): String {
        val text = StringBuilder()
        var depth = 1
        while (depth > 0 && reader.hasNext()) {
            when (reader.next()) {
                XMLStreamConstants.START_ELEMENT -> depth++
                XMLStreamConstants.END_ELEMENT -> depth--
                XMLStreamConstants.CHARACTERS,
                XMLStreamConstants.CDATA -> text.append(reader.text)
            }
        }
        return text.toString()
    }

    private fun articleOf(fields: Map<String, String>): NewsArticle? {
        val publishedAt = fields[PUB_DATE]?.let(::instantOf) ?: return null
        return try {
            NewsArticle(
                title = plain(fields[TITLE].orEmpty()).take(MAX_TITLE_CHARS),
                summary = plain(fields[DESCRIPTION].orEmpty()).take(MAX_SUMMARY_CHARS),
                url = fields[LINK].orEmpty().trim(),
                publishedAt = publishedAt,
            )
        } catch (e: InvalidValueException) {
            null
        }
    }

    private fun instantOf(text: String): Instant? =
        try {
            ZonedDateTime.parse(
                    text.trim().replace(COLON_OFFSET, "$1$2"),
                    DateTimeFormatter.RFC_1123_DATE_TIME,
                )
                .toInstant()
        } catch (e: DateTimeParseException) {
            null
        }

    // 요약에는 HTML이 섞여 오므로 태그를 벗기고 흔한 엔티티만 글자로 바꿈
    private fun plain(html: String): String =
        ENTITIES.entries
            .fold(html.replace(TAG, " ")) { text, (entity, char) -> text.replace(entity, char) }
            .replace(WHITESPACE, " ")
            .trim()

    private const val ITEM = "item"
    private const val TITLE = "title"
    private const val LINK = "link"
    private const val DESCRIPTION = "description"
    private const val PUB_DATE = "pubDate"
    private const val MAX_TITLE_CHARS = 500
    private const val MAX_SUMMARY_CHARS = 2_000
    private val WANTED = setOf(TITLE, LINK, DESCRIPTION, PUB_DATE)
    private val COLON_OFFSET = Regex("([+-]\\d{2}):(\\d{2})$")
    private val TAG = Regex("<[^>]*>")
    private val WHITESPACE = Regex("\\s+")
    private val ENTITIES =
        mapOf(
            "&nbsp;" to " ",
            "&lt;" to "<",
            "&gt;" to ">",
            "&quot;" to "\"",
            "&#39;" to "'",
            "&amp;" to "&",
        )
    private val FACTORY: XMLInputFactory =
        XMLInputFactory.newFactory().apply {
            setProperty(XMLInputFactory.SUPPORT_DTD, false)
            setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
            setProperty(XMLInputFactory.IS_COALESCING, true)
        }
}
