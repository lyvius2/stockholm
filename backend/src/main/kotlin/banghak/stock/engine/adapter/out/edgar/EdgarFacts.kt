package banghak.stock.engine.adapter.out.edgar

import banghak.stock.core.domain.market.FinancialStatements
import banghak.stock.core.domain.market.FinancialYear
import banghak.stock.core.domain.market.StatementBasis
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.core.JsonToken
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import java.io.InputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

/**
 * company facts의 값 하나.
 *
 * @param start 기간 값(손익)의 시작일. 시점 값(재무상태표)이면 null
 * @param filed 그 값을 실은 보고서의 제출일. 같은 값이 여러 보고서에 실리면 가장 늦게 제출된 것이 최신본임
 */
internal data class EdgarFact(
    val start: LocalDate?,
    val end: LocalDate,
    val value: BigDecimal,
    val form: String,
    val filed: LocalDate,
    val accessionNo: String,
)

/**
 * company facts JSON을 흘려 읽어 필요한 태그의 값만 모음.
 * 모양은 `facts.us-gaap.<태그>.units.<단위>[{start?, end, val, accn, fy, fp, form, filed, frame?}]`임.
 * 전체를 메모리에 올리지 않고, 쓰지 않는 태그는 건너뜀.
 */
internal object EdgarFacts {
    private val mapper = ObjectMapper()

    fun read(stream: InputStream): Map<String, List<EdgarFact>> {
        val found = mutableMapOf<String, List<EdgarFact>>()
        mapper.factory.createParser(stream).use { parser ->
            if (parser.nextToken() != JsonToken.START_OBJECT) return found
            eachField(parser) { name ->
                if (name == "facts")
                    eachField(parser) { taxonomy -> readTaxonomy(parser, taxonomy, found) }
                else parser.skipChildren()
            }
        }
        return found
    }

    private fun readTaxonomy(
        parser: JsonParser,
        taxonomy: String,
        found: MutableMap<String, List<EdgarFact>>,
    ) {
        if (taxonomy != US_GAAP) {
            parser.skipChildren()
            return
        }
        eachField(parser) { tag ->
            if (tag in EdgarAnnualStatements.TAGS) found[tag] = factsOf(mapper.readTree(parser))
            else parser.skipChildren()
        }
    }

    // 지금 객체의 필드를 차례로 돌며, 값의 첫 토큰에 선 채로 [onField]를 부름
    private inline fun eachField(parser: JsonParser, onField: (String) -> Unit) {
        while (parser.nextToken() == JsonToken.FIELD_NAME) {
            val name = parser.currentName()
            parser.nextToken()
            onField(name)
        }
    }

    // 금액(USD)과 주당 금액(USD/shares)만 봄.
    // 주식 수 같은 다른 단위는 쓰지 않음
    private fun factsOf(tag: JsonNode): List<EdgarFact> = UNITS.flatMap { unit ->
        tag.path("units").path(unit).mapNotNull(::factOf)
    }

    private fun factOf(row: JsonNode): EdgarFact? =
        try {
            EdgarFact(
                start =
                    row.path("start").asText("").takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
                end = LocalDate.parse(row.path("end").asText()),
                value = row.path("val").decimalValue(),
                form = row.path("form").asText(),
                filed = LocalDate.parse(row.path("filed").asText()),
                accessionNo = row.path("accn").asText(),
            )
        } catch (e: DateTimeParseException) {
            null
        }

    private const val US_GAAP = "us-gaap"
    private val UNITS = listOf("USD", "USD/shares")
}

/**
 * company facts에서 연간 재무제표를 고르는 규칙.
 * 연간 보고서(10-K)에는 비교용으로 앞선 해의 값도 함께 실리고 그 줄의 회계연도 표시는 보고서의 것이라, 회계연도는 값의 기간 종료일로 가림: 손익은 기간이 한
 * 해(350~380일)인 값, 재무상태표는 그 종료일의 시점 값.
 * 같은 값이 여러 보고서에 실리면(재표시) 가장 늦게 제출된 것을 씀.
 * 회사마다 쓰는 태그가 달라 후보를 앞에서부터 찾음(매출은 2018년 무렵 Revenues에서 RevenueFromContract…로 넘어간 회사가 많음).
 */
internal object EdgarAnnualStatements {
    private val REVENUE =
        listOf(
            "Revenues",
            "RevenueFromContractWithCustomerExcludingAssessedTax",
            "RevenueFromContractWithCustomerIncludingAssessedTax",
            "SalesRevenueNet",
        )
    private val GROSS_PROFIT = listOf("GrossProfit")
    private val OPERATING_INCOME = listOf("OperatingIncomeLoss")
    private val NET_INCOME = listOf("NetIncomeLoss")
    private val EARNINGS_PER_SHARE = listOf("EarningsPerShareDiluted", "EarningsPerShareBasic")
    private val ASSETS = listOf("Assets")
    private val LIABILITIES = listOf("Liabilities")
    private val LIABILITIES_AND_EQUITY = listOf("LiabilitiesAndStockholdersEquity")
    private val EQUITY =
        listOf(
            "StockholdersEquity",
            "StockholdersEquityIncludingPortionAttributableToNoncontrollingInterest",
        )

    /** 읽어 둘 태그 전부. */
    val TAGS: Set<String> =
        (REVENUE +
                GROSS_PROFIT +
                OPERATING_INCOME +
                NET_INCOME +
                EARNINGS_PER_SHARE +
                ASSETS +
                LIABILITIES +
                LIABILITIES_AND_EQUITY +
                EQUITY)
            .toSet()

    fun of(facts: Map<String, List<EdgarFact>>): FinancialStatements? {
        val picker = Picker(facts)
        // 회계연도는 순이익이 적힌 해로 정하고, 순이익이 없으면 매출이 적힌 해로 정함
        val yearEnds =
            picker.annualEnds(NET_INCOME).ifEmpty { picker.annualEnds(REVENUE) }.take(YEARS)
        val latest = yearEnds.firstOrNull() ?: return null
        val receiptNo =
            (picker.flow(NET_INCOME, latest) ?: picker.flow(REVENUE, latest))?.accessionNo
                ?: return null
        return FinancialStatements(
            StatementBasis.CONSOLIDATED,
            receiptNo,
            yearEnds.map(picker::yearOf),
        )
    }

    private class Picker(private val facts: Map<String, List<EdgarFact>>) {
        fun annualEnds(tags: List<String>): List<LocalDate> =
            tags
                .flatMap { facts[it].orEmpty() }
                .filter(::isAnnualFlow)
                .map { it.end }
                .distinct()
                .sortedDescending()

        fun yearOf(end: LocalDate): FinancialYear {
            val equity = stock(EQUITY, end)?.value
            return FinancialYear(
                year = end.year,
                revenue = flow(REVENUE, end)?.value?.let(::usd),
                grossProfit = flow(GROSS_PROFIT, end)?.value?.let(::usd),
                operatingIncome = flow(OPERATING_INCOME, end)?.value?.let(::usd),
                netIncome = flow(NET_INCOME, end)?.value?.let(::usd),
                assets = stock(ASSETS, end)?.value?.let(::usd),
                liabilities = liabilitiesOf(end, equity)?.let(::usd),
                equity = equity?.let(::usd),
                earningsPerShare = flow(EARNINGS_PER_SHARE, end)?.value?.let(::usd),
            )
        }

        /** 그 종료일에 끝나는 한 해짜리 값. */
        fun flow(tags: List<String>, end: LocalDate): EdgarFact? =
            latestOf(tags) { it.end == end && isAnnualFlow(it) }

        /** 그 종료일의 시점 값. */
        private fun stock(tags: List<String>, end: LocalDate): EdgarFact? =
            latestOf(tags) { it.end == end && it.start == null && isAnnualReport(it) }

        // 부채총계를 따로 적지 않는 회사는 부채와 자본 총계에서 자본을 뺌
        private fun liabilitiesOf(end: LocalDate, equity: BigDecimal?): BigDecimal? =
            stock(LIABILITIES, end)?.value
                ?: stock(LIABILITIES_AND_EQUITY, end)?.value?.let { total ->
                    equity?.let { total - it }
                }

        private fun latestOf(tags: List<String>, matches: (EdgarFact) -> Boolean): EdgarFact? =
            tags.firstNotNullOfOrNull { tag ->
                facts[tag].orEmpty().filter(matches).maxByOrNull { it.filed }
            }

        private fun isAnnualFlow(fact: EdgarFact): Boolean {
            val start = fact.start ?: return false
            return isAnnualReport(fact) && ChronoUnit.DAYS.between(start, fact.end) in YEAR_DAYS
        }

        private fun isAnnualReport(fact: EdgarFact): Boolean = fact.form.startsWith(ANNUAL_FORM)

        // 달러 금액은 센트 자리로 맞춤(주당이익은 센트까지 적힘)
        private fun usd(value: BigDecimal): Money = Money.of(value, Currency.USD)
    }

    private const val YEARS = 3
    private const val ANNUAL_FORM = "10-K"
    // 52·53주 회계연도를 쓰는 회사가 있어 한 해의 길이를 넉넉히 봄
    private val YEAR_DAYS = 350L..380L
}
