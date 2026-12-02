package banghak.stock.engine.adapter.out.dart

import banghak.stock.core.domain.account.CredentialFields
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.DisclosurePage
import banghak.stock.core.port.DisclosurePort
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.shared.config.RuntimeProfiles
import com.fasterxml.jackson.annotation.JsonProperty
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Query

data class DartDisclosureList(
    val status: String = "",
    val message: String = "",
    @JsonProperty("total_count") val totalCount: Int = 0,
    @JsonProperty("total_page") val totalPage: Int = 0,
    val list: List<DartDisclosureRow> = emptyList(),
)

data class DartDisclosureRow(
    @JsonProperty("corp_code") val corpCode: String = "",
    @JsonProperty("corp_name") val corpName: String = "",
    @JsonProperty("stock_code") val stockCode: String = "",
    @JsonProperty("report_nm") val reportName: String = "",
    @JsonProperty("rcept_no") val receiptNo: String = "",
    @JsonProperty("flr_nm") val filerName: String = "",
    @JsonProperty("rcept_dt") val receivedOn: String = "",
    val rm: String = "",
)

/**
 * 공시검색.
 * 회사를 지정하지 않으면 기간은 석 달까지이고 한 쪽은 100건이 최대임.
 */
interface DartDisclosureClient {
    @GET("api/list.json")
    fun list(
        @Query("crtfc_key") apiKey: String,
        @Query("bgn_de") from: String,
        @Query("end_de") to: String,
        @Query("page_no") page: Int,
        @Query("page_count") pageSize: Int,
    ): Call<DartDisclosureList>
}

/**
 * DART 공시검색으로 전체 회사의 공시 목록을 받음.
 * 키가 쿼리에 실리므로 요청 주소를 로그·예외에 싣지 않음.
 * DART는 HTTP 200에 상태 코드로 성패를 알림: 000 정상, 013 결과 없음(빈 목록), 그 밖은 받지 못한 것으로 처리함.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class DartDisclosureAdapter(
    private val client: DartDisclosureClient,
    private val secrets: SecretReader,
) : DisclosurePort {
    @CircuitBreaker(name = "dart", fallbackMethod = "listUnavailable")
    override fun list(from: LocalDate, to: LocalDate, page: Int): DisclosurePage {
        val key =
            secrets.read(SecretKey.shared(CredentialKind.DART.secretName(CredentialFields.VALUE)))
                ?: throw SecretMissingException("DART 키가 등록되어 있지 않습니다")
        // 쓰고 나면 원본과 복사본을 모두 지움.
        // Retrofit에 넘기는 String은 불변이라 지울 수 없음
        val revealed = key.reveal()
        val response =
            try {
                client
                    .list(String(revealed), from.format(DAY), to.format(DAY), page, PAGE_SIZE)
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
            OK -> DisclosurePage(body.list.mapNotNull(::entryOf), body.totalCount, body.totalPage)
            NO_DATA -> DisclosurePage(emptyList(), 0, 0)
            else -> throw DisclosureUnavailableException(reasonOf(body.status))
        }
    }

    fun listUnavailable(
        from: LocalDate,
        to: LocalDate,
        page: Int,
        cause: Throwable,
    ): DisclosurePage =
        throw (cause as? DomainException
            ?: DisclosureUnavailableException("DART에 연결하지 못했습니다(${cause::class.simpleName})"))

    // 접수번호나 날짜가 규격과 다른 줄은 버림.
    // 종목코드가 우리 형식과 다르면 비상장으로 취급함
    private fun entryOf(row: DartDisclosureRow): KrDisclosureEntry? =
        try {
            KrDisclosureEntry(
                receiptNo = row.receiptNo,
                corpCode = row.corpCode,
                corpName = row.corpName,
                symbol = symbolOf(row.stockCode),
                reportName = row.reportName,
                filerName = row.filerName,
                receivedOn = LocalDate.parse(row.receivedOn, DAY),
                remark = row.rm,
            )
        } catch (e: InvalidValueException) {
            null
        } catch (e: DateTimeParseException) {
            null
        }

    private fun symbolOf(stockCode: String): Symbol? =
        if (stockCode.isBlank()) null
        else
            try {
                Symbol(Market.KR, stockCode.trim())
            } catch (e: InvalidValueException) {
                null
            }

    private fun reasonOf(status: String): String =
        when (status) {
            "010",
            "011" -> "DART 키가 틀렸거나 사용할 수 없습니다. 공유 키 설정에서 DART 키를 다시 등록하세요"
            "012" -> "DART가 허용하지 않은 IP에서 접속했습니다"
            "020" -> "DART의 하루 호출 한도를 넘었습니다. 자정이 지나면 다시 받습니다"
            "800" -> "DART가 점검 중입니다"
            else -> "DART가 예상과 다른 상태를 돌려주었습니다: $status"
        }

    companion object {
        private const val OK = "000"
        private const val NO_DATA = "013"

        // DART가 한 쪽에 주는 최대 건수(더 크게 요청해도 100건만 옴)
        private const val PAGE_SIZE = 100
        private val DAY: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE
    }
}
