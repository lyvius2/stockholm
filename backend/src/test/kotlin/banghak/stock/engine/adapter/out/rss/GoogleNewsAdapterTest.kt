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
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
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
 * 뉴스 검색 피드 받기를 WireMock으로 검증함.
 * 실제 Google News는 부르지 않음.
 */
class GoogleNewsAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private lateinit var adapter: GoogleNewsAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        val config =
            ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(),
                KftcProperties(),
            )
        adapter =
            GoogleNewsAdapter(
                config.rssFeedClient(),
                GoogleNewsProperties("http://127.0.0.1:${server.port()}/rss/search?hl=ko&q="),
            )
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("검색어를 주소에 인코딩해 붙여 묻고, 받은 기사를 출처 google-news로 내놓음")
    fun searchesByEncodedKeyword() {
        server.stubFor(
            get(urlPathEqualTo("/rss/search"))
                .withQueryParam("q", equalTo("삼성전자 우"))
                .willReturn(
                    aResponse()
                        .withBody(RssParserTest.feed(RssParserTest.item(title = "삼성전자 실적 - 한국경제")))
                )
        )

        val articles = adapter.search("삼성전자 우")

        assertThat(articles.single().title).isEqualTo("삼성전자 실적 - 한국경제")
        assertThat(adapter.source).isEqualTo("google-news")
    }

    @Test
    @DisplayName("받지 못하면 뉴스를 받지 못했다는 예외로 알림")
    fun failsAsNewsUnavailable() {
        server.stubFor(get(urlPathEqualTo("/rss/search")).willReturn(aResponse().withStatus(503)))

        assertThatThrownBy { adapter.search("삼성전자") }
            .isInstanceOf(NewsUnavailableException::class.java)
    }
}
