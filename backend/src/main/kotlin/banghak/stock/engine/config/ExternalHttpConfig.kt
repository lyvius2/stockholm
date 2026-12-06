package banghak.stock.engine.config

import banghak.stock.engine.adapter.out.dart.DartCompanyClient
import banghak.stock.engine.adapter.out.dart.DartCorpCodeClient
import banghak.stock.engine.adapter.out.dart.DartDisclosureClient
import banghak.stock.engine.adapter.out.dart.DartDividendClient
import banghak.stock.engine.adapter.out.dart.DartDocumentClient
import banghak.stock.engine.adapter.out.dart.DartFinancialsClient
import banghak.stock.engine.adapter.out.edgar.EdgarArchiveClient
import banghak.stock.engine.adapter.out.edgar.EdgarFactsClient
import banghak.stock.engine.adapter.out.edgar.EdgarSubmissionsClient
import banghak.stock.engine.adapter.out.edgar.EdgarTickerClient
import banghak.stock.engine.adapter.out.fred.FredObservationsClient
import banghak.stock.engine.adapter.out.kftc.KftcAccountClient
import banghak.stock.engine.adapter.out.kftc.KftcOAuthClient
import banghak.stock.engine.adapter.out.kis.KisMasterFileClient
import banghak.stock.engine.adapter.out.krx.KrxDailyTradeClient
import banghak.stock.engine.adapter.out.krx.KrxProperties
import banghak.stock.engine.adapter.out.llm.AnthropicMessagesClient
import banghak.stock.engine.adapter.out.llm.AnthropicModelsClient
import banghak.stock.engine.adapter.out.llm.DeepSeekModelsClient
import banghak.stock.engine.adapter.out.llm.OllamaChatClient
import banghak.stock.engine.adapter.out.llm.OllamaTagsClient
import banghak.stock.engine.adapter.out.llm.OpenAiChatClient
import banghak.stock.engine.adapter.out.llm.OpenAiModelsClient
import banghak.stock.engine.adapter.out.massive.MassiveDividendClient
import banghak.stock.engine.adapter.out.massive.MassiveReferenceClient
import banghak.stock.engine.adapter.out.massive.MassiveShortInterestClient
import banghak.stock.engine.adapter.out.naver.NaverSearchClient
import banghak.stock.engine.adapter.out.odcloud.OdcloudNpsCatalogClient
import banghak.stock.engine.adapter.out.odcloud.OdcloudNpsClient
import banghak.stock.engine.adapter.out.odcloud.OdcloudNpsDataClient
import banghak.stock.engine.adapter.out.rss.GoogleNewsProperties
import banghak.stock.engine.adapter.out.rss.RssFeedClient
import banghak.stock.engine.adapter.out.rss.RssProperties
import banghak.stock.engine.adapter.out.slack.SlackAuthClient
import banghak.stock.shared.config.RetrofitFactory
import banghak.stock.shared.config.RuntimeProfiles
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Profile

/**
 * 엔드포인트 그룹마다 Retrofit 인터페이스 하나 + 빈 하나.
 * 공통 OkHttpClient를 함께 사용함.
 */
@Configuration
@Profile(RuntimeProfiles.ENGINE)
@EnableConfigurationProperties(
    ExternalEndpointProperties::class,
    KftcProperties::class,
    RssProperties::class,
    GoogleNewsProperties::class,
    KrxProperties::class,
)
class ExternalHttpConfig(
    private val retrofit: RetrofitFactory,
    private val endpoints: ExternalEndpointProperties,
    private val kftc: KftcProperties,
) {
    @Bean fun openAiModelsClient(): OpenAiModelsClient = create(endpoints.openaiBaseUrl)

    @Bean fun anthropicModelsClient(): AnthropicModelsClient = create(endpoints.anthropicBaseUrl)

    @Bean fun deepSeekModelsClient(): DeepSeekModelsClient = create(endpoints.deepseekBaseUrl)

    /**
     * Ollama 주소는 사용자가 넣는 값이므로 호출마다 @Url로 받음.
     * 기본 주소는 자리만 채움.
     */
    @Bean fun ollamaTagsClient(): OllamaTagsClient = create("http://127.0.0.1:11434/")

    @Bean fun openAiChatClient(): OpenAiChatClient = createLlm(endpoints.openaiBaseUrl)

    @Bean
    fun anthropicMessagesClient(): AnthropicMessagesClient = createLlm(endpoints.anthropicBaseUrl)

    /** 주소는 호출마다 @Url로 받음. */
    @Bean fun ollamaChatClient(): OllamaChatClient = createLlm("http://127.0.0.1:11434/")

    @Bean fun dartCompanyClient(): DartCompanyClient = create(endpoints.dartBaseUrl)

    @Bean fun dartCorpCodeClient(): DartCorpCodeClient = create(endpoints.dartBaseUrl)

    @Bean fun dartDisclosureClient(): DartDisclosureClient = create(endpoints.dartBaseUrl)

    @Bean fun dartFinancialsClient(): DartFinancialsClient = create(endpoints.dartBaseUrl)

    @Bean fun dartDividendClient(): DartDividendClient = create(endpoints.dartBaseUrl)

    @Bean fun dartDocumentClient(): DartDocumentClient = create(endpoints.dartBaseUrl)

    @Bean fun edgarTickerClient(): EdgarTickerClient = create(endpoints.secWwwBaseUrl)

    @Bean fun edgarArchiveClient(): EdgarArchiveClient = create(endpoints.secWwwBaseUrl)

    @Bean fun edgarSubmissionsClient(): EdgarSubmissionsClient = create(endpoints.secDataBaseUrl)

    @Bean fun edgarFactsClient(): EdgarFactsClient = create(endpoints.secDataBaseUrl)

    @Bean fun fredObservationsClient(): FredObservationsClient = create(endpoints.fredBaseUrl)

    @Bean fun massiveReferenceClient(): MassiveReferenceClient = create(endpoints.massiveBaseUrl)

    @Bean fun massiveDividendClient(): MassiveDividendClient = create(endpoints.massiveBaseUrl)

    @Bean
    fun massiveShortInterestClient(): MassiveShortInterestClient = create(endpoints.massiveBaseUrl)

    @Bean fun naverSearchClient(): NaverSearchClient = create(endpoints.naverBaseUrl)

    @Bean fun odcloudNpsClient(): OdcloudNpsClient = create(endpoints.odcloudBaseUrl)

    @Bean
    fun odcloudNpsCatalogClient(): OdcloudNpsCatalogClient = create(endpoints.odcloudDocsBaseUrl)

    @Bean fun odcloudNpsDataClient(): OdcloudNpsDataClient = create(endpoints.odcloudBaseUrl)

    @Bean fun slackAuthClient(): SlackAuthClient = create(endpoints.slackBaseUrl)

    @Bean fun krxDailyTradeClient(): KrxDailyTradeClient = create(endpoints.krxBaseUrl)

    /** 피드 주소는 호출마다 @Url로 받으므로 기본 주소는 자리만 채움. */
    @Bean fun rssFeedClient(): RssFeedClient = create("https://localhost/")

    @Bean fun kisMasterFileClient(): KisMasterFileClient = create(endpoints.kisMasterBaseUrl)

    @Bean fun kftcOAuthClient(): KftcOAuthClient = create(kftc.baseUrl)

    @Bean fun kftcAccountClient(): KftcAccountClient = create(kftc.baseUrl)

    private inline fun <reified T> createLlm(baseUrl: String): T =
        retrofit.createUnhurried(baseUrl.toHttpUrl()).create(T::class.java)

    private inline fun <reified T> create(baseUrl: String): T =
        retrofit.create(baseUrl.toHttpUrl()).create(T::class.java)
}
