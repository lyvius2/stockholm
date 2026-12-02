package banghak.stock.engine.adapter.out.rss

import banghak.stock.core.domain.error.NewsUnavailableException
import banghak.stock.engine.config.ExternalEndpointProperties
import banghak.stock.engine.config.ExternalHttpConfig
import banghak.stock.engine.config.KftcProperties
import banghak.stock.shared.config.HttpProperties
import banghak.stock.shared.config.OkHttpConfig
import banghak.stock.shared.config.RetrofitFactory
import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * RSS 받기를 WireMock으로 검증함.
 * 실제 언론사 피드는 부르지 않음.
 */
class RssNewsAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private lateinit var adapter: RssNewsAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        val base = "http://127.0.0.1:${server.port()}"
        val properties =
            RssProperties(
                listOf(
                    RssProperties.Feed("경제", "$base/economy.xml"),
                    RssProperties.Feed("증권", "$base/stock.xml"),
                )
            )
        val config =
            ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(),
                KftcProperties(),
            )
        adapter = RssNewsAdapter(config.rssFeedClient(), properties)
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("설정한 피드를 출처 rss로 내놓고, 피드 주소에서 기사를 받음")
    fun fetchesConfiguredFeed() {
        server.stubFor(
            get(urlPathEqualTo("/economy.xml"))
                .willReturn(
                    aResponse()
                        .withBody(RssParserTest.feed(RssParserTest.item(title = "반도체 수출 증가")))
                )
        )

        assertThat(adapter.feeds.map { it.source to it.name })
            .containsExactly("rss" to "경제", "rss" to "증권")
        assertThat(adapter.fetch(adapter.feeds.first()).map { it.title })
            .containsExactly("반도체 수출 증가")
    }

    @Test
    @DisplayName("피드가 오류를 주거나 XML이 아니면 뉴스 받기 실패로 알림")
    fun failsOnErrorOrBrokenFeed() {
        server.stubFor(get(urlPathEqualTo("/economy.xml")).willReturn(aResponse().withStatus(503)))
        server.stubFor(get(urlPathEqualTo("/stock.xml")).willReturn(aResponse().withBody("<html>")))

        adapter.feeds.forEach { feed ->
            assertThatThrownBy { adapter.fetch(feed) }
                .isInstanceOf(NewsUnavailableException::class.java)
        }
    }

    @Test
    @DisplayName("fallback은 도메인 예외는 그대로, 그 밖의 원인은 뉴스 받기 실패로 바꿔 던짐")
    fun fallbackWrapsCause() {
        val feed = adapter.feeds.first()
        val domain = NewsUnavailableException("이미 도메인 예외")

        assertThatThrownBy { adapter.fetchUnavailable(feed, domain) }.isSameAs(domain)
        assertThatThrownBy { adapter.fetchUnavailable(feed, IllegalStateException("서킷 열림")) }
            .isInstanceOf(NewsUnavailableException::class.java)
    }
}
