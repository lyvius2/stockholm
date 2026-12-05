package banghak.stock.engine.adapter.out.massive

import banghak.stock.core.domain.market.DividendAmount
import banghak.stock.core.domain.market.DividendDecision
import banghak.stock.core.domain.market.DividendKind
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.port.UsDividendPort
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

data class MassiveDividends(
    val status: String = "",
    val results: List<MassiveDividend> = emptyList(),
)

data class MassiveDividend(
    val id: String = "",
    @JsonProperty("record_date") val recordDate: String? = null,
    @JsonProperty("pay_date") val payDate: String? = null,
    @JsonProperty("declaration_date") val declarationDate: String? = null,
    @JsonProperty("ex_dividend_date") val exDividendDate: String? = null,
    val frequency: Int? = null,
    @JsonProperty("cash_amount") val cashAmount: BigDecimal? = null,
    @JsonProperty("split_adjusted_cash_amount") val splitAdjustedCashAmount: BigDecimal? = null,
    val currency: String? = null,
    @JsonProperty("distribution_type") val distributionType: String? = null,
)

/**
 * 배당 내역.
 * 정렬은 `열.asc|desc` 꼴이고 한 번에 5000건까지 받을 수 있음(Massive 문서).
 */
interface MassiveDividendClient {
    @GET("stocks/v1/dividends")
    fun dividends(
        @Header("Authorization") authorization: String,
        @Query("ticker") ticker: String,
        @Query("sort") sort: String,
        @Query("limit") limit: Int,
    ): Call<MassiveDividends>
}

/**
 * Massive에서 미국 종목의 배당 내역(선언일·배당락일·기준일·지급일·주당 현금)을 받음.
 * 금액은 뒤에 있은 주식 분할을 반영한 값(`split_adjusted_cash_amount`)을 씀: 수익률의 분모인 토스 일봉이 수정주가이기 때문임.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class MassiveDividendAdapter(
    private val client: MassiveDividendClient,
    private val gateway: MassiveGateway,
) : UsDividendPort {
    @CircuitBreaker(name = "massive", fallbackMethod = "decisionsUnavailable")
    override fun decisions(symbol: Symbol): List<DividendDecision> =
        gateway
            .execute(client.dividends(gateway.authorization(), symbol.code, NEWEST_FIRST, LIMIT))
            .results
            .mapNotNull(::decisionOf)

    fun decisionsUnavailable(symbol: Symbol, cause: Throwable): List<DividendDecision> =
        MassiveGateway.unavailable(cause)

    // 날짜나 금액이 없거나 달러가 아닌 줄은 버림
    private fun decisionOf(row: MassiveDividend): DividendDecision? {
        val exDate = dateOf(row.exDividendDate)
        val recordDate = dateOf(row.recordDate) ?: exDate ?: return null
        val amount = (row.splitAdjustedCashAmount ?: row.cashAmount)?.takeIf { it.signum() > 0 }
        if (amount == null || row.currency != Currency.USD.name) return null
        return DividendDecision(
            receiptNo = row.id,
            receivedOn = dateOf(row.declarationDate) ?: recordDate,
            kind = kindOf(row),
            recordDate = recordDate,
            payableOn = dateOf(row.payDate),
            commonPerShare = DividendAmount(amount, Currency.USD),
            preferredPerShare = null,
            exDate = exDate,
        )
    }

    // 정해진 주기를 벗어난 배당(special·supplemental·irregular)은 주기와 상관없이 특별배당으로 봄
    private fun kindOf(row: MassiveDividend): DividendKind =
        when {
            row.distributionType in OFF_SCHEDULE_TYPES -> DividendKind.SPECIAL
            else -> KIND_BY_FREQUENCY[row.frequency] ?: DividendKind.OTHER
        }

    private fun dateOf(text: String?): LocalDate? =
        try {
            text?.takeIf { it.isNotBlank() }?.let(LocalDate::parse)
        } catch (e: DateTimeParseException) {
            null
        }

    companion object {
        private const val NEWEST_FIRST = "ex_dividend_date.desc"
        // 분기배당 25년치.
        // 월배당 종목은 최근 여덟 해쯤이 들어옴
        private const val LIMIT = 100
        private val OFF_SCHEDULE_TYPES = setOf("special", "supplemental", "irregular")
        private val KIND_BY_FREQUENCY =
            mapOf(
                12 to DividendKind.MONTHLY,
                4 to DividendKind.QUARTERLY,
                2 to DividendKind.SEMIANNUAL,
                1 to DividendKind.ANNUAL,
            )
    }
}
