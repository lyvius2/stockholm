package banghak.stock.learning

import banghak.stock.engine.adapter.out.rss.RssParser
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * 국내 뉴스 출처 학습 테스트(읽기 전용): 네이버 검색(NAVER API HUB)과 RSS.
 * 응답의 모양(필드·발행 시각 형식·건수)만 기록하고 기사 제목·요약은 남기지 않음(네이버 약관은 검색 결과 저장을 금지함).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NewsFeedLearningTest : LearningTestSupport() {
    private val mapper = ObjectMapper()
    private val notes = LearningNotes("news")
    private lateinit var client: OkHttpClient

    @BeforeAll
    fun prepare() {
        client = httpClient()
        notes.reset()
    }

    @Test
    @DisplayName("네이버 검색: 뉴스·블로그·카페의 필드와 발행 시각 형식, 제목의 강조 태그 여부를 기록함")
    fun naverSearch() {
        val clientId = requireSecret("NAVER_CLIENT_ID")
        val clientSecret = requireSecret("NAVER_CLIENT_SECRET")
        val statuses =
            listOf("news", "blog", "cafearticle").map { kind ->
                Thread.sleep(CALL_GAP_MILLIS)
                val url =
                    "$NAVER/search/v1/$kind"
                        .toHttpUrl()
                        .newBuilder()
                        .addQueryParameter("query", QUERY)
                        .addQueryParameter("display", "5")
                        .addQueryParameter("sort", "date")
                        .build()
                val request =
                    Request.Builder()
                        .url(url)
                        .header("X-NCP-APIGW-API-KEY-ID", clientId)
                        .header("X-NCP-APIGW-API-KEY", clientSecret)
                        .build()
                client.newCall(request).execute().use { response ->
                    val body: JsonNode =
                        runCatching { mapper.readTree(response.body.string()) }.getOrNull()
                            ?: mapper.createObjectNode()
                    val first = body.path("items").firstOrNull()
                    notes.finding(
                        "네이버 $kind: HTTP ${response.code}, 최상위 ${body.fieldNames().asSequence().toList()}, total ${body.path("total").asText()}, " +
                            "항목 필드 ${first?.fieldNames()?.asSequence()?.toList()}, 날짜 ${first?.let { dateOf(it) }}, " +
                            "제목에 강조 태그 ${body.path("items").any { "<b>" in it.path("title").asText() }}, HTML 엔티티 ${body.path("items").any { "&" in it.path("title").asText() }}"
                    )
                    if (response.code != 200) notes.finding("네이버 $kind 오류 본문: $body")
                    response.code
                }
            }

        assertThat(statuses.first()).isEqualTo(200)
    }

    @Test
    @DisplayName("RSS: 피드마다 받아지는지와 항목 수, 항목의 태그, 발행 시각 형식을 기록함")
    fun rssFeeds() {
        val statuses = FEEDS.map { (label, url) ->
            Thread.sleep(CALL_GAP_MILLIS)
            val request =
                Request.Builder().url(url).header("User-Agent", "Stockholm/learning").build()
            runCatching {
                client.newCall(request).execute().use { response ->
                    val xml = response.body.string()
                    val item = ITEM.find(xml)?.value.orEmpty()
                    notes.finding(
                        "RSS $label: HTTP ${response.code}, ${xml.length}자, Content-Type ${response.header("Content-Type")}, 항목 ${ITEM.findAll(xml).count()}, " +
                            "항목 태그 ${TAG.findAll(item).map { it.groupValues[1] }.distinct().toList()}, pubDate ${PUB_DATE.find(item)?.groupValues?.get(1)}"
                    )
                    response.code
                }
            }
                .getOrElse {
                    notes.finding("RSS $label: 받지 못함(${it::class.simpleName})")
                    0
                }
        }

        assertThat(statuses).contains(200)
    }

    @Test
    @DisplayName("제품의 RSS 해석기가 실제 언론사 피드 셋에서 기사를 읽고 발행 시각을 모두 해석함")
    fun productionParserReadsRealFeeds() {
        FEEDS.drop(1).forEach { (label, url) ->
            Thread.sleep(CALL_GAP_MILLIS)
            val request =
                Request.Builder().url(url).header("User-Agent", "Stockholm/learning").build()
            client.newCall(request).execute().use { response ->
                val bytes = response.body.bytes()
                val articles = RssParser.parse(bytes)
                val items = ITEM.findAll(String(bytes, Charsets.UTF_8)).count()
                notes.finding(
                    "제품 해석기 $label: 항목 $items 중 기사 ${articles.size}, 요약 있는 기사 ${articles.count { it.summary.isNotBlank() }}"
                )

                assertThat(articles).hasSize(items)
            }
        }
    }

    private fun dateOf(item: JsonNode): String =
        listOf("pubDate", "postdate").firstNotNullOfOrNull { name ->
            item.path(name).asText().takeIf { it.isNotBlank() }?.let { "$name=$it" }
        } ?: "없음"

    companion object {
        private const val NAVER = "https://naverapihub.apigw.ntruss.com"
        private const val QUERY = "삼성전자"
        private const val CALL_GAP_MILLIS = 500L
        private val ITEM = Regex("<item[ >].*?</item>", RegexOption.DOT_MATCHES_ALL)
        private val TAG = Regex("<([A-Za-z:]+)[ >]")
        private val PUB_DATE = Regex("<pubDate>(.*?)</pubDate>")
        private val FEEDS =
            listOf(
                "Google News(종목명 검색)" to
                    "https://news.google.com/rss/search?q=%EC%82%BC%EC%84%B1%EC%A0%84%EC%9E%90&hl=ko&gl=KR&ceid=KR:ko",
                "연합뉴스 경제" to "https://www.yna.co.kr/rss/economy.xml",
                "한국경제 증권" to "https://www.hankyung.com/feed/finance",
                "매일경제 증권" to "https://www.mk.co.kr/rss/50200011/",
            )
    }
}
