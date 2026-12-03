package banghak.stock.engine.adapter.out.dart

import banghak.stock.core.domain.account.CredentialFields
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.market.DividendDecision
import banghak.stock.core.port.DividendDisclosurePort
import banghak.stock.core.port.DividendReceipt
import banghak.stock.core.port.DividendReceiptPage
import banghak.stock.core.port.DividendReceiptQuery
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.shared.config.RuntimeProfiles
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.io.ByteArrayInputStream
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.zip.ZipInputStream
import okhttp3.ResponseBody
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Query

/** 한 회사의 거래소 공시 목록과 공시 원문. */
interface DartDividendClient {
    @GET("api/list.json")
    fun exchangeDisclosures(
        @Query("crtfc_key") apiKey: String,
        @Query("corp_code") corpCode: String,
        @Query("bgn_de") from: String,
        @Query("end_de") to: String,
        @Query("pblntf_ty") disclosureType: String,
        @Query("page_no") page: Int,
        @Query("page_count") pageSize: Int,
    ): Call<DartDisclosureList>

    @GET("api/document.xml")
    fun document(
        @Query("crtfc_key") apiKey: String,
        @Query("rcept_no") receiptNo: String,
    ): Call<ResponseBody>
}

/**
 * DART에서 배당 결정 공시를 찾고 원문에서 배당 내용을 읽음.
 * 현금ㆍ현물배당결정은 거래소 수시공시라 주요사항보고서 API에 없어, 회사의 거래소 공시 목록을 보고서 이름으로 거름.
 * 지주회사가 함께 공시하는 자회사의 배당 결정은 그 회사 주식의 배당이 아니므로 넣지 않음.
 * 회사를 지정하면 공시검색의 석 달 제한이 없어 여러 해를 한 번에 물을 수 있음(학습 테스트로 확인).
 * 원문은 zip으로 오고, 원문이 없으면 zip이 아닌 상태 문서가 옴.
 * 키가 쿼리에 실리므로 요청 주소를 로그·예외에 싣지 않음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class DartDividendAdapter(
    private val client: DartDividendClient,
    private val secrets: SecretReader,
) : DividendDisclosurePort {
    @CircuitBreaker(name = "dart", fallbackMethod = "receiptPageUnavailable")
    override fun receiptPage(query: DividendReceiptQuery, page: Int): DividendReceiptPage {
        val body =
            bodyOf(
                withKey {
                    client
                        .exchangeDisclosures(
                            it,
                            query.corpCode,
                            query.from.format(DAY),
                            query.to.format(DAY),
                            EXCHANGE_DISCLOSURE,
                            page,
                            PAGE_SIZE,
                        )
                        .execute()
                }
            )
        return when (body.status) {
            OK -> DividendReceiptPage(receiptsOf(body.list), body.totalPage)
            NO_DATA -> DividendReceiptPage(emptyList(), 0)
            else -> throw DisclosureUnavailableException("DART가 예상과 다른 상태를 돌려주었습니다: ${body.status}")
        }
    }

    fun receiptPageUnavailable(
        query: DividendReceiptQuery,
        page: Int,
        cause: Throwable,
    ): DividendReceiptPage = throw unavailable(cause)

    @CircuitBreaker(name = "dart", fallbackMethod = "decisionUnavailable")
    override fun decision(receipt: DividendReceipt): DividendDecision {
        val bytes =
            bodyOf(withKey { client.document(it, receipt.receiptNo).execute() }).use { it.bytes() }
        if (!isZip(bytes)) {
            if (statusOf(bytes) == NO_FILE) return DartDividendDocument.unreadable(receipt)
            throw DisclosureUnavailableException("DART가 공시 원문을 주지 않았습니다: ${statusOf(bytes)}")
        }
        val document = firstEntryOf(bytes) ?: return DartDividendDocument.unreadable(receipt)
        return DartDividendDocument.decisionOf(receipt, document)
    }

    fun decisionUnavailable(receipt: DividendReceipt, cause: Throwable): DividendDecision =
        throw unavailable(cause)

    private fun receiptsOf(rows: List<DartDisclosureRow>): List<DividendReceipt> =
        rows.filter { DIVIDEND_DECISION.matches(it.reportName.trim()) }.mapNotNull(::receiptOf)

    // 쓰고 나면 원본과 복사본을 모두 지움.
    // Retrofit에 넘기는 String은 불변이라 지울 수 없음.
    // 호출이 서킷 브레이커가 붙은 메서드 안에 그대로 들어가도록 inline으로 둠
    private inline fun <T> withKey(call: (String) -> Response<T>): Response<T> {
        val key =
            secrets.read(SecretKey.shared(CredentialKind.DART.secretName(CredentialFields.VALUE)))
                ?: throw SecretMissingException("DART 키가 등록되어 있지 않습니다")
        val revealed = key.reveal()
        try {
            return call(String(revealed))
        } catch (e: IOException) {
            throw DisclosureUnavailableException("DART에 연결하지 못했습니다(${e::class.simpleName})")
        } finally {
            revealed.fill(Char.MIN_VALUE)
            key.wipe()
        }
    }

    private fun <T> bodyOf(response: Response<T>): T {
        if (!response.isSuccessful)
            throw DisclosureUnavailableException("DART가 오류를 돌려주었습니다: HTTP ${response.code()}")
        return response.body() ?: throw DisclosureUnavailableException("DART 응답이 비어 있습니다")
    }

    private fun receiptOf(row: DartDisclosureRow): DividendReceipt? =
        try {
            DividendReceipt(row.receiptNo, LocalDate.parse(row.receivedOn, DAY))
        } catch (e: DateTimeParseException) {
            null
        }

    private fun isZip(bytes: ByteArray): Boolean =
        bytes.size > 1 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()

    private fun statusOf(bytes: ByteArray): String =
        STATUS.find(String(bytes, Charsets.UTF_8))?.groupValues?.get(1) ?: "알 수 없음"

    private fun firstEntryOf(bytes: ByteArray): ByteArray? =
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            zip.nextEntry?.let { zip.readNBytes(MAX_DOCUMENT_BYTES) }
        }

    private fun unavailable(cause: Throwable): DomainException =
        cause as? DomainException
            ?: DisclosureUnavailableException("DART에 연결하지 못했습니다(${cause::class.simpleName})")

    companion object {
        private const val OK = "000"
        private const val NO_DATA = "013"
        private const val NO_FILE = "014"
        private const val EXCHANGE_DISCLOSURE = "I"
        private const val PAGE_SIZE = 100
        private const val MAX_DOCUMENT_BYTES = 2 * 1024 * 1024
        private val DAY: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE
        // 정정 표시([기재정정] 등)만 앞에 붙은 "현금ㆍ현물배당결정"만 고름.
        // 지주회사는 자회사의 배당도 "현금ㆍ현물배당결정(자회사의 주요경영사항)"으로 공시하므로 뒤에 다른 말이 붙은 것은 버림.
        // 가운뎃점 글자가 서식마다 달라 두 낱말 사이는 느슨하게 맞춤
        private val DIVIDEND_DECISION = Regex("^(\\[[^\\]]+\\]\\s*)*현금.{0,2}현물배당결정$")
        private val STATUS = Regex("<status>(\\d+)</status>")
    }
}
