package banghak.stock.engine.adapter.out.edgar

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.pension.PensionHolding
import banghak.stock.core.domain.pension.PensionHoldingsSnapshot
import banghak.stock.core.domain.pension.PensionSource
import banghak.stock.core.port.PensionHoldingsPort
import banghak.stock.shared.config.RuntimeProfiles
import banghak.stock.shared.util.CallPacer
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.io.ByteArrayInputStream
import java.io.IOException
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamException
import okhttp3.ResponseBody
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path
import retrofit2.http.Streaming

/**
 * 제출 목록.
 * 열마다 배열이고 같은 자리의 값끼리 한 제출임.
 */
data class EdgarSubmissions(val filings: Filings = Filings()) {
    data class Filings(val recent: Recent = Recent())

    data class Recent(
        val accessionNumber: List<String> = emptyList(),
        val filingDate: List<String> = emptyList(),
        val reportDate: List<String> = emptyList(),
        val form: List<String> = emptyList(),
        val acceptanceDateTime: List<String> = emptyList(),
        val items: List<String> = emptyList(),
        val primaryDocument: List<String> = emptyList(),
    )
}

data class EdgarDirectory(val directory: Listing = Listing()) {
    data class Listing(val item: List<Item> = emptyList())

    data class Item(val name: String = "")
}

interface EdgarSubmissionsClient {
    @GET("submissions/CIK{cik}.json")
    fun submissions(
        @Header("User-Agent") userAgent: String,
        @Path("cik") cik: String,
    ): Call<EdgarSubmissions>
}

interface EdgarArchiveClient {
    @GET("Archives/edgar/data/{cik}/{accession}/index.json")
    fun index(
        @Header("User-Agent") userAgent: String,
        @Path("cik") cik: String,
        @Path("accession") accession: String,
    ): Call<EdgarDirectory>

    @Streaming
    @GET("Archives/edgar/data/{cik}/{accession}/{file}")
    fun file(
        @Header("User-Agent") userAgent: String,
        @Path("cik") cik: String,
        @Path("accession") accession: String,
        @Path("file") file: String,
    ): Call<ResponseBody>
}

/**
 * 국민연금이 SEC에 낸 13F 보고서에서 미국 상장분 보유 종목을 읽음.
 * 제출 목록에서 13F-HR과 정정본(13F-HR/A)을 찾고, 접수 폴더의 정보표 XML을 읽음.
 * 정보표 파일 이름은 접수마다 달라 문서 목록에서 `primary_doc.xml`이 아닌 XML을 고름.
 * 평가액은 2023년 1월 3일 제출분부터 달러 단위이고 그 전에는 천 달러 단위임.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class EdgarPensionHoldingsAdapter(
    private val submissions: EdgarSubmissionsClient,
    private val archive: EdgarArchiveClient,
    private val userAgent: EdgarUserAgent,
) : PensionHoldingsPort {
    override val source = PensionSource.EDGAR_13F
    private val pacer = CallPacer(MIN_INTERVAL)

    @CircuitBreaker(name = "edgar", fallbackMethod = "catalogUnavailable")
    override fun catalog(): List<PensionDataset> {
        val recent = receive(submissions.submissions(userAgent.value(), NPS_CIK)).filings.recent
        return recent.form.indices.mapNotNull { index -> datasetOf(recent, index) }
    }

    @CircuitBreaker(name = "edgar", fallbackMethod = "fetchUnavailable")
    override fun fetch(dataset: PensionDataset, fetchedAt: Instant): PensionHoldingsSnapshot {
        val agent = userAgent.value()
        val folder = dataset.datasetId.replace("-", "")
        val files = receive(archive.index(agent, NPS_FOLDER, folder)).directory.item.map { it.name }
        val table =
            files.firstOrNull { it.endsWith(XML) && it != PRIMARY_DOCUMENT }
                ?: throw DisclosureUnavailableException("13F 보고서에 정보표 파일이 없습니다")
        val xml = receive(archive.file(agent, NPS_FOLDER, folder, table)).use(::limited)
        val holdings = ranked(rowsOf(xml), unitOf(dataset))
        // 빈 자료를 저장하면 그 보고서를 다시 받지 않게 되므로, 종목이 하나도 없으면 읽지 못한 것으로 봄
        if (holdings.isEmpty()) throw DisclosureUnavailableException("13F 정보표에서 종목을 읽지 못했습니다")
        val isPartial =
            dataset.isAmendment &&
                !isRestatement(
                    receive(archive.file(agent, NPS_FOLDER, folder, PRIMARY_DOCUMENT))
                        .use(::limited)
                )
        return PensionHoldingsSnapshot(dataset, holdings, fetchedAt, isPartial)
    }

    fun catalogUnavailable(cause: Throwable): List<PensionDataset> = throw unavailable(cause)

    fun fetchUnavailable(
        dataset: PensionDataset,
        fetchedAt: Instant,
        cause: Throwable,
    ): PensionHoldingsSnapshot = throw unavailable(cause)

    private fun <T : Any> receive(call: Call<T>): T {
        pacer.await()
        val response =
            try {
                call.execute()
            } catch (e: IOException) {
                throw DisclosureUnavailableException("SEC에 연결하지 못했습니다(${e::class.simpleName})")
            }
        if (!response.isSuccessful)
            throw DisclosureUnavailableException("SEC가 자료를 주지 않았습니다: HTTP ${response.code()}")
        return response.body() ?: throw DisclosureUnavailableException("SEC 응답이 비어 있습니다")
    }

    // 날짜가 비었거나 형식이 다른 줄은 버림
    private fun datasetOf(recent: EdgarSubmissions.Recent, index: Int): PensionDataset? {
        val form = recent.form[index]
        if (form != FORM && form != AMENDED_FORM) return null
        return try {
            PensionDataset(
                source = source,
                datasetId = recent.accessionNumber[index],
                asOf = LocalDate.parse(recent.reportDate[index]),
                publishedOn = LocalDate.parse(recent.filingDate[index]),
                title = form,
                isAmendment = form == AMENDED_FORM,
            )
        } catch (e: DateTimeParseException) {
            null
        } catch (e: IndexOutOfBoundsException) {
            null
        } catch (e: InvalidValueException) {
            null
        }
    }

    // 정정 보고서는 전체를 다시 낸 것(RESTATEMENT)과 종목을 더하기만 한 것(NEW HOLDINGS)이 있음
    private fun isRestatement(primaryDocument: ByteArray): Boolean =
        AMENDMENT_TYPE.find(String(primaryDocument, Charsets.UTF_8))?.groupValues?.get(1)?.trim() ==
            RESTATEMENT

    private fun limited(body: ResponseBody): ByteArray {
        val bytes = body.byteStream().readNBytes(MAX_TABLE_BYTES + 1)
        if (bytes.size > MAX_TABLE_BYTES) throw DisclosureUnavailableException("13F 정보표가 너무 큽니다")
        return bytes
    }

    private fun rowsOf(xml: ByteArray): List<Row> =
        try {
            val reader = FACTORY.createXMLStreamReader(ByteArrayInputStream(xml))
            try {
                val rows = mutableListOf<Row>()
                var fields = mutableMapOf<String, String>()
                while (reader.hasNext()) {
                    when (reader.next()) {
                        XMLStreamConstants.START_ELEMENT ->
                            if (reader.localName == INFO_TABLE) fields = mutableMapOf()
                            else if (reader.localName in WANTED)
                                fields[reader.localName] = reader.elementText.trim()
                        XMLStreamConstants.END_ELEMENT ->
                            if (reader.localName == INFO_TABLE) rowOf(fields)?.let { rows += it }
                    }
                }
                rows
            } finally {
                reader.close()
            }
        } catch (e: XMLStreamException) {
            throw DisclosureUnavailableException("13F 정보표를 읽지 못했습니다(XML 형식이 아닙니다)")
        }

    private fun rowOf(fields: Map<String, String>): Row? {
        val cusip = fields[CUSIP].orEmpty()
        val value = fields[VALUE]?.toBigDecimalOrNull()
        if (cusip.isBlank() || value == null) return null
        // 주식이 아니라 채권 액면(PRN)으로 적힌 줄은 주식 수로 치지 않음
        val shares =
            if (fields[AMOUNT_TYPE] == SHARES) fields[AMOUNT]?.toBigDecimalOrNull() else null
        return Row(cusip, fields[ISSUER].orEmpty().ifBlank { cusip }, value, shares)
    }

    // 같은 종목이 여러 줄로 나뉘어 있으면 합침.
    // 한 줄이라도 주식 수를 모르면 합계도 모르는 것으로 둠
    private fun ranked(rows: List<Row>, unit: BigDecimal): List<PensionHolding> =
        rows
            .groupBy { it.cusip }
            .values
            .map { sameIssue ->
                Row(
                    sameIssue.first().cusip,
                    sameIssue.first().issuer,
                    sameIssue.sumOf { it.value },
                    if (sameIssue.all { it.shares != null })
                        sameIssue.sumOf { it.shares ?: BigDecimal.ZERO }
                    else null,
                )
            }
            .sortedWith(compareByDescending<Row> { it.value }.thenBy { it.cusip })
            .mapIndexed { index, row ->
                PensionHolding(
                    rank = index + 1,
                    companyName = row.issuer,
                    cusip = row.cusip,
                    shares = row.shares,
                    valuation = Money.of(row.value * unit, Currency.USD),
                )
            }

    private fun unitOf(dataset: PensionDataset): BigDecimal =
        if (dataset.publishedOn.isBefore(DOLLAR_UNIT_SINCE)) THOUSAND else BigDecimal.ONE

    private fun unavailable(cause: Throwable): DomainException =
        cause as? DomainException
            ?: DisclosureUnavailableException("SEC에 연결하지 못했습니다(${cause::class.simpleName})")

    private class Row(
        val cusip: String,
        val issuer: String,
        val value: BigDecimal,
        val shares: BigDecimal?,
    )

    companion object {
        // National Pension Service의 SEC 회사 식별자
        private const val NPS_CIK = "0001608046"
        private const val NPS_FOLDER = "1608046"
        private const val FORM = "13F-HR"
        private const val AMENDED_FORM = "13F-HR/A"
        private const val XML = ".xml"
        private const val PRIMARY_DOCUMENT = "primary_doc.xml"
        private const val INFO_TABLE = "infoTable"
        private const val RESTATEMENT = "RESTATEMENT"
        private val AMENDMENT_TYPE = Regex("<(?:\\w+:)?amendmentType>([^<]*)<")
        private const val ISSUER = "nameOfIssuer"
        private const val CUSIP = "cusip"
        private const val VALUE = "value"
        private const val AMOUNT = "sshPrnamt"
        private const val AMOUNT_TYPE = "sshPrnamtType"
        private const val SHARES = "SH"
        private val WANTED = setOf(ISSUER, CUSIP, VALUE, AMOUNT, AMOUNT_TYPE)
        private val THOUSAND = BigDecimal(1_000)
        private val DOLLAR_UNIT_SINCE: LocalDate = LocalDate.of(2023, 1, 3)

        // SEC 공정 접근 정책은 초당 10회임.
        // 그보다 훨씬 느리게 부름
        private val MIN_INTERVAL: Duration = Duration.ofMillis(250)

        // 실제 정보표는 0.3MB 안팎임
        private const val MAX_TABLE_BYTES = 20 * 1024 * 1024
        private val FACTORY: XMLInputFactory =
            XMLInputFactory.newFactory().apply {
                setProperty(XMLInputFactory.SUPPORT_DTD, false)
                setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
            }
    }
}
