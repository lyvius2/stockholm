package banghak.stock.engine.adapter.out.dart

import banghak.stock.core.domain.account.CredentialFields
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.market.FinancialStatements
import banghak.stock.core.domain.market.FinancialYear
import banghak.stock.core.domain.market.StatementBasis
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.port.FundamentalsPort
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.shared.config.RuntimeProfiles
import com.fasterxml.jackson.annotation.JsonProperty
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.io.IOException
import java.math.BigDecimal
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Query

data class DartAccountList(
    val status: String = "",
    val message: String = "",
    val list: List<DartAccountRow> = emptyList(),
)

data class DartAccountRow(
    @JsonProperty("rcept_no") val receiptNo: String = "",
    @JsonProperty("sj_div") val statement: String = "",
    @JsonProperty("account_id") val accountId: String = "",
    @JsonProperty("thstrm_amount") val current: String = "",
    @JsonProperty("frmtrm_amount") val previous: String = "",
    @JsonProperty("bfefrmtrm_amount") val beforePrevious: String = "",
    val currency: String = "",
)

/**
 * 단일회사 전체 재무제표.
 * 사업보고서 하나에 당기·전기·전전기 금액이 함께 옴.
 */
interface DartFinancialsClient {
    @GET("api/fnlttSinglAcntAll.json")
    fun accounts(
        @Query("crtfc_key") apiKey: String,
        @Query("corp_code") corpCode: String,
        @Query("bsns_year") businessYear: Int,
        @Query("reprt_code") reportCode: String,
        @Query("fs_div") basis: String,
    ): Call<DartAccountList>
}

/**
 * DART의 전체 재무제표에서 표준 계정(IFRS 태그)으로 주요 항목을 뽑음.
 * 같은 계정이 자본변동표·현금흐름표에도 나오므로 재무상태표와 손익계산서(없으면 포괄손익계산서)의 줄만 봄.
 * 영업이익은 제조업이 `dart_OperatingIncomeLoss`, 금융업이 `ifrs-full_ProfitLossFromOperatingActivities`로 적고,
 * 금융업에는 매출액·매출총이익에 해당하는 표준 계정이 없음(제조·금융지주·보험 표본으로 확인).
 * 키가 쿼리에 실리므로 요청 주소를 로그·예외에 싣지 않음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class DartFinancialsAdapter(
    private val client: DartFinancialsClient,
    private val secrets: SecretReader,
) : FundamentalsPort {
    @CircuitBreaker(name = "dart", fallbackMethod = "annualUnavailable")
    override fun annual(
        corpCode: String,
        businessYear: Int,
        basis: StatementBasis,
    ): FinancialStatements? {
        val key =
            secrets.read(SecretKey.shared(CredentialKind.DART.secretName(CredentialFields.VALUE)))
                ?: throw SecretMissingException("DART 키가 등록되어 있지 않습니다")
        // 쓰고 나면 원본과 복사본을 모두 지움.
        // Retrofit에 넘기는 String은 불변이라 지울 수 없음
        val revealed = key.reveal()
        val response =
            try {
                client
                    .accounts(
                        String(revealed),
                        corpCode,
                        businessYear,
                        ANNUAL_REPORT,
                        basisCodeOf(basis),
                    )
                    .execute()
            } catch (e: IOException) {
                throw DisclosureUnavailableException("DART에 연결하지 못했습니다(${e::class.simpleName})")
            } finally {
                revealed.fill(Char.MIN_VALUE)
                key.wipe()
            }
        if (!response.isSuccessful)
            throw DisclosureUnavailableException("DART가 오류를 돌려주었습니다: HTTP ${response.code()}")
        val body = response.body() ?: throw DisclosureUnavailableException("DART 응답이 비어 있습니다")
        return when (body.status) {
            OK -> statementsOf(body.list, businessYear, basis)
            NO_DATA -> null
            else -> throw DisclosureUnavailableException("DART가 예상과 다른 상태를 돌려주었습니다: ${body.status}")
        }
    }

    fun annualUnavailable(
        corpCode: String,
        businessYear: Int,
        basis: StatementBasis,
        cause: Throwable,
    ): FinancialStatements? =
        throw (cause as? DomainException
            ?: DisclosureUnavailableException("DART에 연결하지 못했습니다(${cause::class.simpleName})"))

    private fun statementsOf(
        rows: List<DartAccountRow>,
        businessYear: Int,
        basis: StatementBasis,
    ): FinancialStatements? {
        val receiptNo = rows.firstOrNull()?.receiptNo ?: return null
        val picker = AccountPicker(rows)
        val years =
            listOf<(DartAccountRow) -> String>(
                    { it.current },
                    { it.previous },
                    { it.beforePrevious },
                )
                .mapIndexed { index, amountOf -> picker.yearOf(businessYear - index, amountOf) }
                // 전기·전전기 금액이 통째로 없는 연도(상장 첫해 등)는 뺌
                .filter { it.assets != null || it.netIncome != null }
        return FinancialStatements(basis, receiptNo, years)
    }

    private fun basisCodeOf(basis: StatementBasis): String =
        when (basis) {
            StatementBasis.CONSOLIDATED -> "CFS"
            StatementBasis.SEPARATE -> "OFS"
        }

    private class AccountPicker(rows: List<DartAccountRow>) {
        private val balance = rows.filter { it.statement == "BS" }
        // 손익계산서를 따로 내는 회사는 그것을, 포괄손익계산서 하나만 내는 회사는 그것을 봄
        private val income =
            rows.filter { it.statement == "IS" }.ifEmpty { rows.filter { it.statement == "CIS" } }

        fun yearOf(year: Int, amountOf: (DartAccountRow) -> String) =
            FinancialYear(
                year = year,
                revenue = pick(income, REVENUE, amountOf),
                grossProfit = pick(income, GROSS_PROFIT, amountOf),
                operatingIncome = pick(income, OPERATING_INCOME, amountOf),
                netIncome = pick(income, NET_INCOME, amountOf),
                assets = pick(balance, ASSETS, amountOf),
                liabilities = pick(balance, LIABILITIES, amountOf),
                equity = pick(balance, EQUITY, amountOf),
                earningsPerShare = pick(income, EARNINGS_PER_SHARE, amountOf),
            )

        // 계정 후보를 앞에서부터 찾아 금액이 적힌 첫 줄을 씀
        private fun pick(
            rows: List<DartAccountRow>,
            accountIds: List<String>,
            amountOf: (DartAccountRow) -> String,
        ): Money? = accountIds.firstNotNullOfOrNull { id ->
            rows.firstOrNull { it.accountId == id }?.let { moneyOf(amountOf(it), it.currency) }
        }

        private fun moneyOf(amount: String, currency: String): Money? {
            val value = amount.trim().toBigDecimalOrNull() ?: return null
            val unit = Currency.entries.firstOrNull { it.name == currency } ?: return null
            return Money(value, unit)
        }

        private fun String.toBigDecimalOrNull(): BigDecimal? =
            if (NUMBER.matches(this)) BigDecimal(this) else null
    }

    companion object {
        private const val OK = "000"
        private const val NO_DATA = "013"
        private const val ANNUAL_REPORT = "11011"
        private val NUMBER = Regex("-?\\d+(\\.\\d+)?")
        private val REVENUE = listOf("ifrs-full_Revenue")
        private val GROSS_PROFIT = listOf("ifrs-full_GrossProfit")
        private val OPERATING_INCOME =
            listOf("dart_OperatingIncomeLoss", "ifrs-full_ProfitLossFromOperatingActivities")
        private val NET_INCOME = listOf("ifrs-full_ProfitLoss")
        private val ASSETS = listOf("ifrs-full_Assets")
        private val LIABILITIES = listOf("ifrs-full_Liabilities")
        private val EQUITY = listOf("ifrs-full_Equity")
        private val EARNINGS_PER_SHARE = listOf("ifrs-full_BasicEarningsLossPerShare")
    }
}
