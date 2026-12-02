package banghak.stock.engine.adapter.out.dart

import banghak.stock.core.domain.account.CredentialFields
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.knowledge.KrCorp
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.CorpDirectoryPort
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.shared.config.RuntimeProfiles
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamException
import javax.xml.stream.XMLStreamReader
import okhttp3.ResponseBody
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.Streaming

/**
 * 고유번호 파일.
 * 정상이면 zip(안에 XML 하나), 오류면 zip이 아닌 상태 문서가 옴.
 */
interface DartCorpCodeClient {
    @Streaming
    @GET("api/corpCode.xml")
    fun corpCodes(@Query("crtfc_key") apiKey: String): Call<ResponseBody>
}

/**
 * DART 고유번호 파일에서 종목코드가 있는 법인만 읽음.
 * 파일은 풀면 30MB(회사 12만 개)라 메모리에 올리지 않고 흘려 읽음.
 * 키가 쿼리에 실리므로 요청 주소를 로그·예외에 싣지 않음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class DartCorpCodeAdapter(
    private val client: DartCorpCodeClient,
    private val secrets: SecretReader,
) : CorpDirectoryPort {
    @CircuitBreaker(name = "dart", fallbackMethod = "listedCorpsUnavailable")
    override fun listedCorps(): List<KrCorp> {
        val key =
            secrets.read(SecretKey.shared(CredentialKind.DART.secretName(CredentialFields.VALUE)))
                ?: throw SecretMissingException("DART 키가 등록되어 있지 않습니다")
        // 쓰고 나면 원본과 복사본을 모두 지움.
        // Retrofit에 넘기는 String은 불변이라 지울 수 없음
        val revealed = key.reveal()
        val response =
            try {
                client.corpCodes(String(revealed)).execute()
            } catch (e: IOException) {
                throw DisclosureUnavailableException("DART에 연결하지 못했습니다(${e::class.simpleName})")
            } finally {
                revealed.fill(Char.MIN_VALUE)
                key.wipe()
            }
        if (!response.isSuccessful)
            throw DisclosureUnavailableException("DART가 오류를 돌려주었습니다: HTTP ${response.code()}")
        val body = response.body() ?: throw DisclosureUnavailableException("DART 응답이 비어 있습니다")
        return body.use { onePerSymbol(read(it.byteStream())) }
    }

    fun listedCorpsUnavailable(cause: Throwable): List<KrCorp> =
        throw (cause as? DomainException
            ?: DisclosureUnavailableException("DART에 연결하지 못했습니다(${cause::class.simpleName})"))

    private fun read(stream: InputStream): List<Row> =
        try {
            ZipInputStream(stream).use { zip ->
                // 키가 틀리거나 한도를 넘으면 zip이 아닌 상태 문서가 와서 항목이 없음
                zip.nextEntry ?: throw DisclosureUnavailableException("DART가 고유번호 파일을 주지 않았습니다")
                val reader = FACTORY.createXMLStreamReader(zip)
                try {
                    rowsOf(reader)
                } finally {
                    reader.close()
                }
            }
        } catch (e: IOException) {
            throw DisclosureUnavailableException("고유번호 파일을 읽지 못했습니다(${e::class.simpleName})")
        } catch (e: XMLStreamException) {
            throw DisclosureUnavailableException("고유번호 파일을 읽지 못했습니다(XML 형식이 아닙니다)")
        }

    private fun rowsOf(reader: XMLStreamReader): List<Row> {
        val rows = mutableListOf<Row>()
        var fields = mutableMapOf<String, String>()
        while (reader.hasNext()) {
            when (reader.next()) {
                XMLStreamConstants.START_ELEMENT ->
                    if (reader.localName == LIST) fields = mutableMapOf()
                    else if (reader.localName in WANTED)
                        fields[reader.localName] = reader.elementText.trim()
                XMLStreamConstants.END_ELEMENT ->
                    if (reader.localName == LIST) rowOf(fields)?.let { rows += it }
            }
            if (rows.size > MAX_LISTED) throw DisclosureUnavailableException("고유번호 파일이 예상보다 큽니다")
        }
        return rows
    }

    // 종목코드가 없는 회사(비상장)와 형식이 다른 줄은 버림
    private fun rowOf(fields: Map<String, String>): Row? {
        val stockCode = fields[STOCK_CODE].orEmpty()
        if (stockCode.isBlank()) return null
        return try {
            Row(
                KrCorp(
                    corpCode = fields[CORP_CODE].orEmpty(),
                    symbol = Symbol(Market.KR, stockCode),
                    name = fields[CORP_NAME].orEmpty(),
                    englishName = fields[CORP_ENG_NAME].orEmpty(),
                ),
                fields[MODIFY_DATE].orEmpty(),
            )
        } catch (e: InvalidValueException) {
            null
        }
    }

    // 종목코드가 다른 법인으로 넘어간 경우 파일에 둘 다 남아 있으므로 가장 최근에 고쳐진 법인을 고름
    private fun onePerSymbol(rows: List<Row>): List<KrCorp> =
        rows
            .groupBy { it.corp.symbol }
            .values
            .map { sameSymbol ->
                sameSymbol
                    .maxWith(compareBy<Row> { it.modifiedOn }.thenBy { it.corp.corpCode })
                    .corp
            }

    private class Row(val corp: KrCorp, val modifiedOn: String)

    companion object {
        private const val LIST = "list"
        private const val CORP_CODE = "corp_code"
        private const val CORP_NAME = "corp_name"
        private const val CORP_ENG_NAME = "corp_eng_name"
        private const val STOCK_CODE = "stock_code"
        private const val MODIFY_DATE = "modify_date"
        private val WANTED = setOf(CORP_CODE, CORP_NAME, CORP_ENG_NAME, STOCK_CODE, MODIFY_DATE)

        // 실제로는 4천여 개임.
        // 이보다 훨씬 많으면 다른 파일로 봄
        private const val MAX_LISTED = 50_000
        private val FACTORY: XMLInputFactory =
            XMLInputFactory.newFactory().apply {
                setProperty(XMLInputFactory.SUPPORT_DTD, false)
                setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
            }
    }
}
