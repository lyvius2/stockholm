package banghak.stock.engine.adapter.out.odcloud

import banghak.stock.core.domain.account.CredentialCheck
import banghak.stock.core.domain.account.CredentialFields
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.port.CredentialVerifier
import banghak.stock.engine.adapter.out.credential.CredentialChecks
import banghak.stock.engine.adapter.out.credential.RevealedSecrets.asString
import banghak.stock.shared.config.RuntimeProfiles
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Query

data class OdcloudPage(val currentCount: Int = 0, val totalCount: Int = 0)

/**
 * 공공데이터포털(odcloud) 국민연금 해외주식 데이터셋.
 * 연도마다 경로(uddi)가 따로 있어 검증은 2017년 말 데이터셋 하나만 부름.
 * 출처: https://infuser.odcloud.kr/oas/docs?namespace=3070517/v1
 */
interface OdcloudNpsClient {
    @GET("api/3070517/v1/uddi:b9470910-bcb7-4048-82b6-d21d561594ea_201812140934")
    fun holdings2017(
        @Query("serviceKey") serviceKey: String,
        @Query("page") page: Int,
        @Query("perPage") perPage: Int,
    ): Call<OdcloudPage>
}

/**
 * 데이터셋 1행으로 서비스 키를 확인함.
 * 키가 쿼리에 실리므로 예외 메시지(URL)를 밖으로 내지 않음.
 * 포털은 Encoding·Decoding 키 두 가지를 주는데 Retrofit이 다시 인코딩하므로 Decoding 키로 보내야 함.
 * Encoding 키(`%2B` 같은 퍼센트 표기 포함)가 들어오면 풀어서 보냄.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class OdcloudCredentialVerifier(private val client: OdcloudNpsClient) : CredentialVerifier {
    override val kind = CredentialKind.ODCLOUD

    @CircuitBreaker(name = "odcloud-verify", fallbackMethod = "unreachable")
    override fun verify(fields: Map<String, SecretValue>): CredentialCheck {
        val response =
            client
                .holdings2017(decoded(asString(fields.getValue(CredentialFields.VALUE))), 1, 1)
                .execute()
        if (!response.isSuccessful) return CredentialChecks.fromStatus(response)
        // 200이어도 행이 없으면 데이터셋 쪽 문제일 수 있어 검증됐다고 보지 않음
        val page = response.body() ?: return CredentialCheck.Unreachable("공공데이터포털 응답이 비어 있습니다")
        if (page.currentCount < 1) return CredentialCheck.Unreachable("공공데이터포털이 자료를 돌려주지 않았습니다")
        return CredentialCheck.Ok(mapOf("totalCount" to page.totalCount.toString()))
    }

    // URLDecoder는 `+`를 공백으로 바꾸므로 Decoding 키의 `+`가 깨지지 않게 먼저 퍼센트 표기로 바꿈
    private fun decoded(key: String): String =
        if (PERCENT_ENCODED.containsMatchIn(key))
            URLDecoder.decode(key.replace("+", "%2B"), StandardCharsets.UTF_8)
        else key

    fun unreachable(fields: Map<String, SecretValue>, cause: Throwable): CredentialCheck =
        CredentialChecks.unreachable(cause)

    companion object {
        private val PERCENT_ENCODED = Regex("%[0-9A-Fa-f]{2}")
    }
}
