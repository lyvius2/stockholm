package banghak.stock.engine.adapter.out.naver

import banghak.stock.core.domain.account.CredentialCheck
import banghak.stock.core.domain.account.CredentialFields
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.port.CredentialVerifier
import banghak.stock.engine.adapter.out.credential.CredentialChecks
import banghak.stock.engine.adapter.out.credential.RevealedSecrets.asString
import banghak.stock.shared.config.RuntimeProfiles
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query

data class NaverSearchSummary(val total: Int = 0)

/**
 * NAVER API HUB 검색 API(뉴스).
 * 옛 개발자센터(openapi.naver.com)의 키·헤더는 HUB에서 통하지 않음.
 * 출처: https://api.ncloud-docs.com/docs/naver-api-hub-search-news
 */
interface NaverSearchClient {
    @GET("search/v1/news")
    fun news(
        @Header("X-NCP-APIGW-API-KEY-ID") clientId: String,
        @Header("X-NCP-APIGW-API-KEY") clientSecret: String,
        @Query("query") query: String,
        @Query("display") display: Int,
    ): Call<NaverSearchSummary>
}

/**
 * 뉴스 검색 1건(삼성전자)으로 키를 확인함.
 * 틀린 키도, 애플리케이션에 검색 API 권한이 없을 때도 모두 401로 돌아옴(게이트웨이 공통 오류).
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class NaverCredentialVerifier(private val client: NaverSearchClient) : CredentialVerifier {
    override val kind = CredentialKind.NAVER

    @CircuitBreaker(name = "naver-verify", fallbackMethod = "unreachable")
    override fun verify(fields: Map<String, SecretValue>): CredentialCheck {
        val response =
            client
                .news(
                    asString(fields.getValue(CredentialFields.CLIENT_ID)),
                    asString(fields.getValue(CredentialFields.CLIENT_SECRET)),
                    PROBE_QUERY,
                    PROBE_DISPLAY,
                )
                .execute()
        if (!response.isSuccessful) return CredentialChecks.fromStatus(response)
        // 200이어도 검색 결과가 없으면 응답 모양이 다른 것이라 검증됐다고 보지 않음
        val total = response.body()?.total ?: 0
        if (total < 1) return CredentialCheck.Unreachable("네이버 응답에 검색 결과가 없습니다")
        return CredentialCheck.Ok(mapOf("total" to total.toString()))
    }

    fun unreachable(fields: Map<String, SecretValue>, cause: Throwable): CredentialCheck =
        CredentialChecks.unreachable(cause)

    companion object {
        const val PROBE_QUERY = "삼성전자"
        const val PROBE_DISPLAY = 1
    }
}
