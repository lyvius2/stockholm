package banghak.stock.engine.adapter.out.edgar

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.knowledge.UsCompany
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.UsCompanyDirectoryPort
import banghak.stock.shared.config.RuntimeProfiles
import com.fasterxml.jackson.annotation.JsonProperty
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.io.IOException
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Header

data class EdgarTickerRow(
    @JsonProperty("cik_str") val cik: Long = 0,
    val ticker: String = "",
    val title: String = "",
)

/**
 * SEC의 티커 파일.
 * 순번을 키로 한 객체 하나로 옴.
 */
interface EdgarTickerClient {
    @GET("files/company_tickers.json")
    fun tickers(@Header("User-Agent") userAgent: String): Call<Map<String, EdgarTickerRow>>
}

/**
 * SEC 티커 파일에서 미국 종목의 CIK를 읽음.
 * SEC는 User-Agent에 연락처가 없는 요청을 403으로 막으므로 연락처를 붙인 값으로 보냄.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class EdgarTickerAdapter(
    private val client: EdgarTickerClient,
    private val userAgent: EdgarUserAgent,
) : UsCompanyDirectoryPort {
    @CircuitBreaker(name = "edgar", fallbackMethod = "companiesUnavailable")
    override fun companies(): List<UsCompany> {
        val response =
            try {
                client.tickers(userAgent.value()).execute()
            } catch (e: IOException) {
                throw DisclosureUnavailableException("SEC에 연결하지 못했습니다(${e::class.simpleName})")
            }
        if (!response.isSuccessful)
            throw DisclosureUnavailableException("SEC가 티커 파일을 주지 않았습니다: HTTP ${response.code()}")
        return response.body().orEmpty().values.mapNotNull(::companyOf)
    }

    fun companiesUnavailable(cause: Throwable): List<UsCompany> =
        throw (cause as? DomainException
            ?: DisclosureUnavailableException("SEC에 연결하지 못했습니다(${cause::class.simpleName})"))

    // 우리 종목 형식에 맞지 않는 티커는 버림
    private fun companyOf(row: EdgarTickerRow): UsCompany? =
        try {
            UsCompany(
                UsCompany.cikOf(row.cik),
                Symbol(Market.US, row.ticker.trim().uppercase()),
                row.title.trim(),
            )
        } catch (e: InvalidValueException) {
            null
        }
}
