package banghak.stock.engine.adapter.out.rss

import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.error.NewsUnavailableException
import banghak.stock.core.domain.knowledge.NewsArticle
import banghak.stock.core.domain.knowledge.NewsFeed
import banghak.stock.core.port.NewsPort
import banghak.stock.shared.config.RuntimeProfiles
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.io.IOException
import okhttp3.ResponseBody
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Streaming
import retrofit2.http.Url

/** 피드 주소는 설정에서 오므로 호출마다 전체 주소를 받음. */
interface RssFeedClient {
    @Streaming @GET fun feed(@Url url: String): Call<ResponseBody>
}

/**
 * 받아 올 RSS 피드 목록.
 *
 * @property feeds 비어 있으면 RSS 수집을 하지 않음
 */
@ConfigurationProperties("stockholm.news.rss")
data class RssProperties(val feeds: List<Feed> = emptyList()) {
    data class Feed(val name: String, val url: String)
}

/**
 * 언론사 RSS에서 제목·요약·링크·발행 시각을 받음.
 * 키가 필요 없고 발행 시각이 정확해 국내 뉴스의 1차 출처로 사용함.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class RssNewsAdapter(private val client: RssFeedClient, properties: RssProperties) : NewsPort {
    override val feeds: List<NewsFeed> = properties.feeds.map { NewsFeed(SOURCE, it.name, it.url) }

    @CircuitBreaker(name = "rss", fallbackMethod = "fetchUnavailable")
    override fun fetch(feed: NewsFeed): List<NewsArticle> {
        val response =
            try {
                client.feed(feed.url).execute()
            } catch (e: IOException) {
                throw NewsUnavailableException("${feed.name} 피드를 받지 못했습니다(${e::class.simpleName})")
            }
        if (!response.isSuccessful)
            throw NewsUnavailableException("${feed.name} 피드를 받지 못했습니다: HTTP ${response.code()}")
        val body = response.body() ?: throw NewsUnavailableException("${feed.name} 피드가 비어 있습니다")
        return RssParser.parse(body.use(::limited))
    }

    fun fetchUnavailable(feed: NewsFeed, cause: Throwable): List<NewsArticle> =
        throw (cause as? DomainException
            ?: NewsUnavailableException("${feed.name} 피드를 받지 못했습니다(${cause::class.simpleName})"))

    // 피드는 믿을 수 없는 입력이므로 크기를 제한함
    private fun limited(body: ResponseBody): ByteArray {
        val bytes = body.byteStream().readNBytes(MAX_FEED_BYTES + 1)
        if (bytes.size > MAX_FEED_BYTES) throw NewsUnavailableException("뉴스 피드가 너무 큽니다")
        return bytes
    }

    companion object {
        const val SOURCE = "rss"

        // 실제 피드는 0.1MB 안팎임
        private const val MAX_FEED_BYTES = 5 * 1024 * 1024
    }
}
