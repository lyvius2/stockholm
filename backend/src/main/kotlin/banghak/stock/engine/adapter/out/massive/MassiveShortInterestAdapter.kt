package banghak.stock.engine.adapter.out.massive

import banghak.stock.core.domain.market.FreeFloat
import banghak.stock.core.domain.market.ShortInterestReport
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.ShortInterestPort
import banghak.stock.shared.config.RuntimeProfiles
import com.fasterxml.jackson.annotation.JsonProperty
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query

data class MassiveShortInterests(val results: List<MassiveShortInterest> = emptyList())

data class MassiveShortInterest(
    @JsonProperty("settlement_date") val settlementDate: String? = null,
    @JsonProperty("short_interest") val shortInterest: BigDecimal? = null,
    @JsonProperty("avg_daily_volume") val averageDailyVolume: BigDecimal? = null,
    @JsonProperty("days_to_cover") val daysToCover: BigDecimal? = null,
)

data class MassiveFloats(val results: List<MassiveFloat> = emptyList())

data class MassiveFloat(
    @JsonProperty("free_float") val freeFloat: BigDecimal? = null,
    @JsonProperty("effective_date") val effectiveDate: String? = null,
)

/**
 * 공매도 잔고(FINRA, 한 달에 두 번)와 유동 주식 수.
 * 공매도 잔고는 정렬을 주지 않으면 가장 오래된 보고부터 옴(학습 테스트로 확인).
 */
interface MassiveShortInterestClient {
    @GET("stocks/v1/short-interest")
    fun shortInterest(
        @Header("Authorization") authorization: String,
        @Query("ticker") ticker: String,
        @Query("sort") sort: String,
        @Query("limit") limit: Int,
    ): Call<MassiveShortInterests>

    @GET("stocks/vX/float")
    fun freeFloat(
        @Header("Authorization") authorization: String,
        @Query("ticker") ticker: String,
    ): Call<MassiveFloats>
}

/** Massive에서 미국 종목의 공매도 잔고와 유동 주식 수를 받음. */
@Component
@Profile(RuntimeProfiles.ENGINE)
class MassiveShortInterestAdapter(
    private val client: MassiveShortInterestClient,
    private val gateway: MassiveGateway,
) : ShortInterestPort {
    @CircuitBreaker(name = "massive", fallbackMethod = "recentReportsUnavailable")
    override fun recentReports(symbol: Symbol, count: Int): List<ShortInterestReport> =
        gateway
            .execute(
                client.shortInterest(gateway.authorization(), symbol.code, NEWEST_FIRST, count)
            )
            .results
            .mapNotNull(::reportOf)
            .sortedByDescending { it.settlementDate }

    fun recentReportsUnavailable(
        symbol: Symbol,
        count: Int,
        cause: Throwable,
    ): List<ShortInterestReport> = MassiveGateway.unavailable(cause)

    @CircuitBreaker(name = "massive", fallbackMethod = "freeFloatUnavailable")
    override fun freeFloat(symbol: Symbol): FreeFloat? =
        gateway
            .execute(client.freeFloat(gateway.authorization(), symbol.code))
            .results
            .mapNotNull(::freeFloatOf)
            .maxByOrNull { it.effectiveDate }

    fun freeFloatUnavailable(symbol: Symbol, cause: Throwable): FreeFloat? =
        MassiveGateway.unavailable(cause)

    // 결제일이나 잔고가 없는 줄은 버림
    private fun reportOf(row: MassiveShortInterest): ShortInterestReport? {
        val date = dateOf(row.settlementDate) ?: return null
        val shares = row.shortInterest ?: return null
        return ShortInterestReport(date, shares, row.averageDailyVolume, row.daysToCover)
    }

    private fun freeFloatOf(row: MassiveFloat): FreeFloat? {
        val date = dateOf(row.effectiveDate) ?: return null
        return row.freeFloat?.let { FreeFloat(date, it) }
    }

    private fun dateOf(text: String?): LocalDate? =
        try {
            text?.takeIf { it.isNotBlank() }?.let(LocalDate::parse)
        } catch (e: DateTimeParseException) {
            null
        }

    companion object {
        private const val NEWEST_FIRST = "settlement_date.desc"
    }
}
