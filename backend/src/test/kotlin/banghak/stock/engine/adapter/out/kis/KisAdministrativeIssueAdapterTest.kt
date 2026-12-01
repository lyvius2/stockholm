package banghak.stock.engine.adapter.out.kis

import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.engine.config.ExternalEndpointProperties
import banghak.stock.engine.config.ExternalHttpConfig
import banghak.stock.engine.config.KftcProperties
import banghak.stock.shared.config.HttpProperties
import banghak.stock.shared.config.OkHttpConfig
import banghak.stock.shared.config.RetrofitFactory
import banghak.stock.support.MutableClock
import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 마스터 파일 받기를 WireMock으로 검증함.
 * 실제 한국투자증권 서버는 부르지 않음.
 */
class KisAdministrativeIssueAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val clock = MutableClock(Instant.parse("2026-12-01T10:00:00Z"))
    private lateinit var adapter: KisAdministrativeIssueAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        val config =
            ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(kisMasterBaseUrl = "http://127.0.0.1:${server.port()}/"),
                KftcProperties(),
            )
        adapter = KisAdministrativeIssueAdapter(config.kisMasterFileClient(), clock)
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("두 시장의 파일을 합쳐 관리종목을 가리고, 갱신 시각은 더 오래된 파일의 것을 씀")
    fun mergesBothBoards() {
        serve(
            KisMasterBoard.KOSPI,
            master(KisMasterBoard.KOSPI, "0", setOf("000003"), KOSPI_MODIFIED),
        )
        serve(
            KisMasterBoard.KOSDAQ,
            master(KisMasterBoard.KOSDAQ, "1", setOf("100004"), KOSDAQ_MODIFIED),
        )

        val issues = adapter.fetch()

        assertThat(issues.listed).hasSize(KisMasterFixtures.ROWS * 2)
        assertThat(issues.administrative).containsExactlyInAnyOrder("000003", "100004")
        assertThat(issues.publishedAt).isEqualTo(Instant.parse("2026-11-30T09:55:03Z"))
        assertThat(issues.fetchedAt).isEqualTo(clock.instant())
        assertThat(issues.isAdministrative(Symbol(Market.KR, "100004"), clock.instant())).isTrue()
    }

    @Test
    @DisplayName("한 시장이라도 받지 못하면 절반만 아는 사본을 만들지 않고 실패함")
    fun failsWhenOneBoardIsDown() {
        serve(KisMasterBoard.KOSPI, master(KisMasterBoard.KOSPI, "0", emptySet(), KOSPI_MODIFIED))
        serve(KisMasterBoard.KOSDAQ, aResponse().withStatus(503))

        assertThatThrownBy { adapter.fetch() }
            .isInstanceOf(MarketDataUnavailableException::class.java)
    }

    @Test
    @DisplayName("갱신 시각이 없거나 압축 파일이 아니면 실패함")
    fun failsOnMissingTimestampOrBrokenZip() {
        val kospi =
            KisMasterFixtures.zip(KisMasterFixtures.content(KisMasterBoard.KOSPI, "0", emptySet()))
        serve(KisMasterBoard.KOSPI, aResponse().withBody(kospi))
        assertThatThrownBy { adapter.fetch() }
            .isInstanceOf(MarketDataUnavailableException::class.java)

        serve(
            KisMasterBoard.KOSPI,
            aResponse()
                .withHeader("Last-Modified", KOSPI_MODIFIED)
                .withBody("zip 아님".toByteArray()),
        )
        assertThatThrownBy { adapter.fetch() }
            .isInstanceOf(MarketDataUnavailableException::class.java)
    }

    @Test
    @DisplayName("fallback은 도메인 예외는 그대로, 그 밖의 원인은 시세 받기 실패로 바꿔 던짐")
    fun fallbackWrapsCause() {
        val domain = MarketDataUnavailableException("이미 도메인 예외")

        assertThatThrownBy { adapter.fetchUnavailable(domain) }.isSameAs(domain)
        assertThatThrownBy { adapter.fetchUnavailable(IllegalStateException("서킷 열림")) }
            .isInstanceOf(MarketDataUnavailableException::class.java)
    }

    private fun master(
        board: KisMasterBoard,
        prefix: String,
        administrative: Set<String>,
        modified: String,
    ): ResponseDefinitionBuilder =
        aResponse()
            .withHeader("Last-Modified", modified)
            .withBody(
                KisMasterFixtures.zip(KisMasterFixtures.content(board, prefix, administrative))
            )

    private fun serve(board: KisMasterBoard, response: ResponseDefinitionBuilder) {
        server.stubFor(get(urlPathEqualTo("/common/master/${board.zipName}")).willReturn(response))
    }

    companion object {
        private const val KOSPI_MODIFIED = "Tue, 01 Dec 2026 09:55:03 GMT"
        private const val KOSDAQ_MODIFIED = "Mon, 30 Nov 2026 09:55:03 GMT"
    }
}
