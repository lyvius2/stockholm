package banghak.stock.engine.config

import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * 외부 API의 기본 주소.
 * 테스트에서는 WireMock 주소로 교체함.
 * 키는 여기에 두지 않음(Keychain 전용).
 */
@ConfigurationProperties("stockholm.external")
data class ExternalEndpointProperties(
    val openaiBaseUrl: String = "https://api.openai.com/",
    val anthropicBaseUrl: String = "https://api.anthropic.com/",
    val deepseekBaseUrl: String = "https://api.deepseek.com/",
    val dartBaseUrl: String = "https://opendart.fss.or.kr/",
    val fredBaseUrl: String = "https://api.stlouisfed.org/",
    val massiveBaseUrl: String = "https://api.massive.com/",
    val naverBaseUrl: String = "https://naverapihub.apigw.ntruss.com/",
    val odcloudBaseUrl: String = "https://api.odcloud.kr/",
    val odcloudDocsBaseUrl: String = "https://infuser.odcloud.kr/",
    val slackBaseUrl: String = "https://slack.com/",
    val krxBaseUrl: String = "https://data-dbg.krx.co.kr/",
    val kisMasterBaseUrl: String = "https://new.real.download.dws.co.kr/",
    val secWwwBaseUrl: String = "https://www.sec.gov/",
    val secDataBaseUrl: String = "https://data.sec.gov/",
    val tossBaseUrl: String = "https://openapi.tossinvest.com/",
    val tossWebSocketUrl: String = "wss://openapi-ws.tossinvest.com/ws/v1",
)
