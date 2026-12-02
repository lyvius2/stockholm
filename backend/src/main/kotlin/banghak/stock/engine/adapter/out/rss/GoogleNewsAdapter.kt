package banghak.stock.engine.adapter.out.rss

import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.error.NewsUnavailableException
import banghak.stock.core.domain.knowledge.NewsArticle
import banghak.stock.core.port.NewsSearchPort
import banghak.stock.shared.config.RuntimeProfiles
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component

/**
 * Google News 검색 피드의 주소.
 *
 * @property searchUrl 끝에 검색어를 붙여 부르는 주소
 */
@ConfigurationProperties("stockholm.news.google")
data class GoogleNewsProperties(
    val searchUrl: String = "https://news.google.com/rss/search?hl=ko&gl=KR&ceid=KR:ko&q="
)

/**
 * Google News의 검색 RSS에서 낱말이 든 기사의 제목·링크·발행 시각을 받음.
 * 키가 필요 없으며, 종목 서랍을 연 종목만 그때 묻고 미리 돌며 받지 않음.
 * 항목은 100건 안팎이고 제목 끝에 ` - 언론사`가 붙어 오며 링크는 Google을 거쳐 원문으로 넘어감.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class GoogleNewsAdapter(
    private val client: RssFeedClient,
    private val properties: GoogleNewsProperties,
) : NewsSearchPort {
    override val source: String = SOURCE

    @CircuitBreaker(name = "google-news", fallbackMethod = "searchUnavailable")
    override fun search(keyword: String): List<NewsArticle> {
        val url = properties.searchUrl + URLEncoder.encode(keyword, StandardCharsets.UTF_8)
        val response =
            try {
                client.feed(url).execute()
            } catch (e: IOException) {
                throw NewsUnavailableException("뉴스 검색 결과를 받지 못했습니다(${e::class.simpleName})")
            }
        if (!response.isSuccessful)
            throw NewsUnavailableException("뉴스 검색 결과를 받지 못했습니다: HTTP ${response.code()}")
        val body = response.body() ?: throw NewsUnavailableException("뉴스 검색 결과가 비어 있습니다")
        val bytes = body.use { it.byteStream().readNBytes(MAX_FEED_BYTES + 1) }
        // 피드는 믿을 수 없는 입력이므로 크기를 제한함
        if (bytes.size > MAX_FEED_BYTES) throw NewsUnavailableException("뉴스 검색 결과가 너무 큽니다")
        return RssParser.parse(bytes)
    }

    fun searchUnavailable(keyword: String, cause: Throwable): List<NewsArticle> =
        throw (cause as? DomainException
            ?: NewsUnavailableException("뉴스 검색 결과를 받지 못했습니다(${cause::class.simpleName})"))

    companion object {
        const val SOURCE = "google-news"
        private const val MAX_FEED_BYTES = 5 * 1024 * 1024
    }
}
