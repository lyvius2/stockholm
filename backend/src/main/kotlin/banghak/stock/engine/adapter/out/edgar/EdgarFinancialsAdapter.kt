package banghak.stock.engine.adapter.out.edgar

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.market.FinancialStatements
import banghak.stock.core.port.UsFundamentalsPort
import banghak.stock.shared.config.RuntimeProfiles
import banghak.stock.shared.util.CallPacer
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.io.IOException
import java.time.Duration
import okhttp3.ResponseBody
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import retrofit2.http.Streaming

/**
 * 회사의 XBRL 재무 값 전부(company facts).
 * 수 MB라 흘려 읽음.
 */
interface EdgarFactsClient {
    @Streaming
    @GET("api/xbrl/companyfacts/CIK{cik}.json")
    fun facts(
        @Header("User-Agent") userAgent: String,
        @Path("cik") cik: String,
    ): Call<ResponseBody>
}

/**
 * SEC EDGAR의 company facts에서 미국 종목의 연간 재무제표를 뽑음.
 * 응답이 회사마다 수 MB(애플 3.9MB)라 필요한 태그만 흘려 읽고, 값을 고르는 규칙은 [EdgarAnnualStatements]에 있음.
 * 재무제표를 내지 않는 회사(펀드 등)는 자료가 없어 404가 옴.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class EdgarFinancialsAdapter(
    private val client: EdgarFactsClient,
    private val userAgent: EdgarUserAgent,
) : UsFundamentalsPort {
    private val pacer = CallPacer(MIN_INTERVAL)

    @CircuitBreaker(name = "edgar", fallbackMethod = "annualUnavailable")
    override fun annual(cik: String): FinancialStatements? {
        val agent = userAgent.value()
        pacer.await()
        val response =
            try {
                client.facts(agent, cik.padStart(CIK_DIGITS, '0')).execute()
            } catch (e: IOException) {
                throw DisclosureUnavailableException("SEC에 연결하지 못했습니다(${e::class.simpleName})")
            }
        if (response.code() == NOT_FOUND) return null
        if (!response.isSuccessful)
            throw DisclosureUnavailableException("SEC가 자료를 주지 않았습니다: HTTP ${response.code()}")
        val body = response.body() ?: throw DisclosureUnavailableException("SEC 응답이 비어 있습니다")
        return try {
            body.byteStream().use { EdgarAnnualStatements.of(EdgarFacts.read(it)) }
        } catch (e: IOException) {
            throw DisclosureUnavailableException("SEC 재무 자료를 읽지 못했습니다(${e::class.simpleName})")
        }
    }

    fun annualUnavailable(cik: String, cause: Throwable): FinancialStatements? =
        throw (cause as? DomainException
            ?: DisclosureUnavailableException("SEC에 연결하지 못했습니다(${cause::class.simpleName})"))

    companion object {
        private const val CIK_DIGITS = 10
        private const val NOT_FOUND = 404
        // SEC의 초당 10회 한도 안쪽
        private val MIN_INTERVAL: Duration = Duration.ofMillis(200)
    }
}
