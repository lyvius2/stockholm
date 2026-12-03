package banghak.stock.engine.adapter.out.dart

import com.fasterxml.jackson.annotation.JsonProperty
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * DART 응답은 HTTP 200에 `status` 코드로 성패를 알림.
 * `000`이 정상임.
 */
data class DartStatus(val status: String = "", val message: String = "")

interface DartCompanyClient {
    @GET("api/company.json")
    fun company(
        @Query("crtfc_key") apiKey: String,
        @Query("corp_code") corpCode: String,
    ): Call<DartStatus>

    /** 기업개황에서 업종 코드까지 읽음. */
    @GET("api/company.json")
    fun profile(
        @Query("crtfc_key") apiKey: String,
        @Query("corp_code") corpCode: String,
    ): Call<DartCompanyProfile>
}

data class DartCompanyProfile(
    val status: String = "",
    val message: String = "",
    @JsonProperty("induty_code") val industryCode: String = "",
)
