package banghak.stock.engine.adapter.out.odcloud

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.pension.PensionSource
import banghak.stock.engine.config.ExternalEndpointProperties
import banghak.stock.engine.config.ExternalHttpConfig
import banghak.stock.engine.config.KftcProperties
import banghak.stock.shared.config.HttpProperties
import banghak.stock.shared.config.OkHttpConfig
import banghak.stock.shared.config.RetrofitFactory
import banghak.stock.support.MutableClock
import banghak.stock.support.fakes.MemorySecretStore
import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.equalTo
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 국민연금 연간 보유 자료 읽기를 WireMock으로 검증함.
 * 실제 공공데이터포털은 부르지 않고, 행은 학습 테스트가 남긴 표본을 씀.
 */
class OdcloudPensionHoldingsAdapterTest {
    private val server = WireMockServer(wireMockConfig().dynamicPort())
    private val secrets = MemorySecretStore()
    private val key = SecretKey.shared(CredentialKind.ODCLOUD.secretName("VALUE"))
    // 한국 시간 2026-12-03
    private val clock = MutableClock(Instant.parse("2026-12-03T00:00:00Z"))
    private val fetchedAt = Instant.parse("2026-12-03T00:00:00Z")
    private lateinit var adapter: OdcloudPensionHoldingsAdapter

    @BeforeEach
    fun setUp() {
        server.start()
        val base = "http://127.0.0.1:${server.port()}/"
        val config =
            ExternalHttpConfig(
                RetrofitFactory(OkHttpConfig().okHttpClient(HttpProperties())),
                ExternalEndpointProperties(odcloudBaseUrl = base, odcloudDocsBaseUrl = base),
                KftcProperties(),
            )
        adapter =
            OdcloudPensionHoldingsAdapter(
                config.odcloudNpsCatalogClient(),
                config.odcloudNpsDataClient(),
                secrets,
                clock,
            )
        secrets.put(key, SecretValue.of("abc%2Bdef"))
    }

    @AfterEach fun tearDown() = server.stop()

    @Test
    @DisplayName("API 문서의 경로마다 자료 하나로 보고, 기준일은 제목의 연말 표기가 먼저이고 없으면 제목 끝의 날짜임")
    fun catalogFromSwaggerPaths() {
        server.stubFor(
            get(urlPathEqualTo("/oas/docs"))
                .willReturn(
                    aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                            """{"paths":{
                            "/3070517/v1/uddi:aaa_201812140934":{"get":{"summary":"국민연금공단_해외주식 종목별 투자 현황(2017년 말 기준)"}},
                            "/3070517/v1/uddi:bbb":{"get":{"summary":"국민연금공단_해외주식 종목별 투자 현황(2018년 말 기준)_20190926"}},
                            "/3070517/v1/uddi:ccc":{"get":{"summary":"국민연금공단_해외주식 투자정보_20251231"}},
                            "/3070517/v1/uddi:ddd":{"get":{"summary":"날짜가 없는 제목"}}}}"""
                        )
                )
        )

        val datasets = adapter.catalog().associateBy { it.datasetId }

        assertThat(datasets.keys)
            .containsExactlyInAnyOrder("uddi:aaa_201812140934", "uddi:bbb", "uddi:ccc")
        assertThat(datasets.getValue("uddi:aaa_201812140934").asOf)
            .isEqualTo(LocalDate.of(2017, 12, 31))
        assertThat(datasets.getValue("uddi:bbb").asOf).isEqualTo(LocalDate.of(2018, 12, 31))
        assertThat(datasets.getValue("uddi:ccc").asOf).isEqualTo(LocalDate.of(2025, 12, 31))
        assertThat(datasets.values).allMatch {
            it.source == PensionSource.ODCLOUD_ANNUAL &&
                it.publishedOn == LocalDate.of(2026, 12, 3) &&
                !it.isAmendment
        }
        server.verify(
            getRequestedFor(urlPathEqualTo("/oas/docs"))
                .withQueryParam("namespace", equalTo("3070517/v1"))
        )
    }

    @Test
    @DisplayName("연도마다 다른 열 이름과 값 형식을 읽어 평가액은 원 단위로, 비중·지분율은 비율로 바꾸고 평가액이 큰 순으로 순위를 매김")
    fun readsRowsOfDifferentYears() {
        respondRows("uddi:ccc", fixture("20251231"))
        respondRows("uddi:aaa_201812140934", fixture("20181214"))

        val latest = adapter.fetch(dataset("uddi:ccc", 2025), fetchedAt)
        val oldest = adapter.fetch(dataset("uddi:aaa_201812140934", 2017), fetchedAt)

        val nvidia = latest.holdings.first()
        assertThat(nvidia.rank).isEqualTo(1)
        assertThat(nvidia.companyName).isEqualTo("NVIDIA CORP")
        assertThat(nvidia.valuation).isEqualTo(Money.of("26340000000000", Currency.KRW))
        assertThat(nvidia.weight).isEqualTo(Percent.ofPercent("4.79"))
        assertThat(nvidia.stake).isEqualTo(Percent.ofPercent("0.41"))
        assertThat(nvidia.cusip).isNull()
        assertThat(nvidia.shares).isNull()
        assertThat(latest.holdings.map { it.rank }).containsExactly(1, 2, 3)
        val apple = oldest.holdings.first()
        assertThat(apple.companyName).isEqualTo("APPLE INC")
        assertThat(apple.valuation.amount).isEqualByComparingTo("1445534205000")
        assertThat(apple.weight).isEqualTo(Percent.ofPercent("1.33423"))
        server.verify(
            getRequestedFor(urlPathEqualTo("/api/3070517/v1/uddi:ccc"))
                .withQueryParam("serviceKey", equalTo("abc+def"))
                .withQueryParam("perPage", equalTo("10000"))
        )
    }

    @Test
    @DisplayName("키가 없으면 목록부터 키 없음으로 알리고, 종목을 하나도 읽지 못하면 받지 못한 것으로 알림")
    fun missingKeyAndEmptyRows() {
        respondRows("uddi:ccc", """{"data":[{"종목명":"","평가액(억 원)":"-"}]}""")
        assertThatThrownBy { adapter.fetch(dataset("uddi:ccc", 2025), fetchedAt) }
            .isInstanceOf(DisclosureUnavailableException::class.java)

        secrets.delete(key)
        assertThatThrownBy { adapter.catalog() }.isInstanceOf(SecretMissingException::class.java)
    }

    private fun respondRows(datasetId: String, body: String) {
        server.stubFor(
            get(urlPathEqualTo("/api/3070517/v1/$datasetId"))
                .willReturn(
                    aResponse().withHeader("Content-Type", "application/json").withBody(body)
                )
        )
    }

    private fun dataset(id: String, year: Int) =
        PensionDataset(
            PensionSource.ODCLOUD_ANNUAL,
            id,
            LocalDate.of(year, 12, 31),
            LocalDate.of(2026, 12, 3),
            "제목",
        )

    private fun fixture(name: String): String =
        javaClass.getResource("/wiremock/odcloud/$name.json")!!.readText()
}
