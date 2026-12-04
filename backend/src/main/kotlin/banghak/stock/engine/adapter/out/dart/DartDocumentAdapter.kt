package banghak.stock.engine.adapter.out.dart

import banghak.stock.core.domain.account.CredentialFields
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.knowledge.DisclosureBody
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import banghak.stock.core.port.DisclosureDocumentPort
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.shared.config.RuntimeProfiles
import banghak.stock.shared.util.CallPacer
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.io.ByteArrayInputStream
import java.io.IOException
import java.time.Duration
import java.util.zip.ZipInputStream
import okhttp3.ResponseBody
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Query

/** 공시서류 원본 파일. */
interface DartDocumentClient {
    @GET("api/document.xml")
    fun document(
        @Query("crtfc_key") apiKey: String,
        @Query("rcept_no") receiptNo: String,
    ): Call<ResponseBody>
}

/**
 * DART에서 공시 원문을 받아 글로 품.
 * 원문은 zip으로 오고, 원문이 없으면 zip이 아닌 상태 문서가 옴.
 * 정기보고서는 재무제표처럼 숫자가 대부분인 표를 빼고 돌려줌(숫자는 재무제표 API로 따로 받음).
 * 키가 쿼리에 실리므로 요청 주소를 로그·예외에 싣지 않음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class DartDocumentAdapter(
    private val client: DartDocumentClient,
    private val secrets: SecretReader,
) : DisclosureDocumentPort {
    private val pacer = CallPacer(MIN_INTERVAL)

    @CircuitBreaker(name = "dart", fallbackMethod = "bodyUnavailable")
    override fun body(entry: KrDisclosureEntry): DisclosureBody? {
        val key =
            secrets.read(SecretKey.shared(CredentialKind.DART.secretName(CredentialFields.VALUE)))
                ?: throw SecretMissingException("DART 키가 등록되어 있지 않습니다")
        pacer.await()
        // 쓰고 나면 원본과 복사본을 모두 지움.
        // Retrofit에 넘기는 String은 불변이라 지울 수 없음
        val revealed = key.reveal()
        val response =
            try {
                client.document(String(revealed), entry.receiptNo).execute()
            } catch (e: IOException) {
                throw DisclosureUnavailableException("DART에 연결하지 못했습니다(${e::class.simpleName})")
            } finally {
                revealed.fill(Char.MIN_VALUE)
                key.wipe()
            }
        if (!response.isSuccessful)
            throw DisclosureUnavailableException("DART가 오류를 돌려주었습니다: HTTP ${response.code()}")
        val bytes =
            response.body()?.use { it.bytes() }
                ?: throw DisclosureUnavailableException("DART 응답이 비어 있습니다")
        if (!isZip(bytes)) {
            if (statusOf(bytes) in NO_DOCUMENT) return null
            throw DisclosureUnavailableException("DART가 공시 원문을 주지 않았습니다: ${statusOf(bytes)}")
        }
        val tables = if (entry.isPeriodicReport) TablePolicy.DROP_NUMERIC else TablePolicy.KEEP_ALL
        return DisclosureBody(
            filesOf(bytes).flatMap {
                DartDocumentText.sectionsOf(DartDocumentText.decode(it), tables)
            }
        )
    }

    fun bodyUnavailable(entry: KrDisclosureEntry, cause: Throwable): DisclosureBody? =
        throw (cause as? DomainException
            ?: DisclosureUnavailableException("DART에 연결하지 못했습니다(${cause::class.simpleName})"))

    private fun isZip(bytes: ByteArray): Boolean =
        bytes.size > 1 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()

    private fun statusOf(bytes: ByteArray): String =
        STATUS.find(String(bytes, Charsets.UTF_8))?.groupValues?.get(1) ?: "알 수 없음"

    // 첨부가 여럿인 공시도 있어 앞의 몇 개만, 파일마다 한도까지만 읽음(압축을 풀면 터무니없이 커지는 파일 대비)
    private fun filesOf(bytes: ByteArray): List<ByteArray> =
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            generateSequence { zip.nextEntry }
                .take(MAX_FILES)
                .map { zip.readNBytes(MAX_FILE_BYTES) }
                .toList()
        }

    companion object {
        // 014는 원문 파일이 없음, 013은 조회된 자료가 없음(실제 수집에서 받음).
        // 둘 다 다시 물어도 같은 답임
        private val NO_DOCUMENT = setOf("013", "014")
        private const val MAX_FILES = 4
        private const val MAX_FILE_BYTES = 24 * 1024 * 1024
        private val MIN_INTERVAL: Duration = Duration.ofMillis(500)
        private val STATUS = Regex("<status>(\\d+)</status>")
    }
}
