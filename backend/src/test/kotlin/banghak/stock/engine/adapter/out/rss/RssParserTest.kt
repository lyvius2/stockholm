package banghak.stock.engine.adapter.out.rss

import banghak.stock.core.domain.error.NewsUnavailableException
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class RssParserTest {
    @Test
    @DisplayName("피드마다 다른 발행 시각 표기(+0900·+09:00·GMT·한 자리 날짜)를 모두 같은 시각으로 읽음")
    fun lenientPubDates() {
        val dates =
            listOf(
                "Tue, 01 Dec 2026 22:37:20 +0900",
                "Tue, 01 Dec 2026 22:37:20 +09:00",
                "Tue, 1 Dec 2026 22:37:20 +0900",
                "Tue, 01 Dec 2026 13:37:20 GMT",
            )

        val articles = RssParser.parse(feed(dates.joinToString("") { item(pubDate = it) }))

        assertThat(articles.map { it.publishedAt }.distinct())
            .containsExactly(Instant.parse("2026-12-01T13:37:20Z"))
    }

    @Test
    @DisplayName("요약의 HTML 태그와 엔티티를 벗기고, item 안쪽 깊은 요소(media)의 값은 쓰지 않음")
    fun stripsHtmlAndIgnoresNestedElements() {
        val xml =
            feed(
                """<item><title><![CDATA[삼성전자 &amp; SK하이닉스]]></title>
                <link>https://news.example/1</link>
                <description><![CDATA[<p>반도체 <b>수출</b>이&nbsp;늘었다.</p><img src="x.jpg"/>]]></description>
                <media:content url="https://img.example/1.jpg"><media:title>사진 설명</media:title></media:content>
                <pubDate>Tue, 01 Dec 2026 22:37:20 +0900</pubDate></item>"""
            )

        val article = RssParser.parse(xml).single()

        assertThat(article.title).isEqualTo("삼성전자 & SK하이닉스")
        assertThat(article.summary).isEqualTo("반도체 수출 이 늘었다.")
        assertThat(article.url).isEqualTo("https://news.example/1")
    }

    @Test
    @DisplayName("발행 시각을 읽을 수 없거나 제목·링크가 없는 기사는 빼고, 요약이 없는 기사는 받음")
    fun dropsUnusableItems() {
        val xml =
            feed(
                item(title = "시각 없음", pubDate = "어제") +
                    item(title = "", link = "https://news.example/2") +
                    item(title = "링크 없음", link = "javascript:alert(1)") +
                    "<item><title>요약 없음</title><link>https://news.example/4</link>" +
                    "<pubDate>Tue, 01 Dec 2026 22:37:20 +0900</pubDate></item>"
            )

        assertThat(RssParser.parse(xml).map { it.title }).containsExactly("요약 없음")
    }

    @Test
    @DisplayName("XML이 아니면 실패하고, 외부 엔티티를 선언한 문서는 읽지 않음")
    fun rejectsBrokenAndDangerousXml() {
        assertThatThrownBy { RssParser.parse("<html><body>점검 중".toByteArray()) }
            .isInstanceOf(NewsUnavailableException::class.java)
        val xxe =
            """<?xml version="1.0"?><!DOCTYPE rss [<!ENTITY secret SYSTEM "file:///etc/passwd">]>
            <rss><channel><item><title>&secret;</title><link>https://news.example/x</link>
            <pubDate>Tue, 01 Dec 2026 22:37:20 +0900</pubDate></item></channel></rss>"""

        assertThatThrownBy { RssParser.parse(xxe.toByteArray()) }
            .isInstanceOf(NewsUnavailableException::class.java)
    }

    companion object {
        fun feed(items: String): ByteArray =
            """<?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/"><channel><title>피드</title>
            <link>https://news.example</link>$items</channel></rss>"""
                .toByteArray()

        fun item(
            title: String = "제목",
            link: String = "https://news.example/1",
            pubDate: String = "Tue, 01 Dec 2026 22:37:20 +0900",
        ) =
            "<item><title>$title</title><link>$link</link><description>요약</description><pubDate>$pubDate</pubDate></item>"
    }
}
