package banghak.stock.engine.adapter.out.odcloud

import banghak.stock.core.domain.account.CredentialFields
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.pension.PensionHolding
import banghak.stock.core.domain.pension.PensionHoldingsSnapshot
import banghak.stock.core.domain.pension.PensionSource
import banghak.stock.core.port.PensionHoldingsPort
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.shared.config.RuntimeProfiles
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.io.IOException
import java.math.BigDecimal
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

data class OdcloudSwagger(val paths: Map<String, PathItem> = emptyMap()) {
    data class PathItem(val get: Operation = Operation())

    data class Operation(val summary: String = "")
}

data class OdcloudRows(val data: List<Map<String, Any?>> = emptyList())

/** 데이터셋 목록은 키 없이 읽히는 API 문서에서 얻음. */
interface OdcloudNpsCatalogClient {
    @GET("oas/docs") fun docs(@Query("namespace") namespace: String): Call<OdcloudSwagger>
}

interface OdcloudNpsDataClient {
    @GET("api/3070517/v1/{dataset}")
    fun rows(
        @Path("dataset") dataset: String,
        @Query("serviceKey") serviceKey: String,
        @Query("page") page: Int,
        @Query("perPage") perPage: Int,
    ): Call<OdcloudRows>
}

/**
 * 공공데이터포털의 국민연금 해외주식 투자정보(연 1회, 전 지역)를 읽음.
 * 연도마다 경로(uddi)가 따로 있어 API 문서의 경로 목록이 곧 자료 목록이며, 새 경로가 생기면 새 자료임.
 * 기준일은 제목에 "(2017년 말 기준)"처럼 적혀 있으면 그 해 말, 아니면 제목 끝의 날짜임.
 * 출처가 공개한 날을 주지 않으므로 공개일은 처음 본 날로 둠.
 * 열 이름이 연도마다 달라(`평가액(억원)`·`평가액(억 원)`, `지분율(%)`·`지분율(퍼센트)`) 앞머리로 찾고, 값도 문자열과 숫자가 섞여 옴.
 * 종목 식별자는 영문 회사명뿐이고 주식 수는 없음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class OdcloudPensionHoldingsAdapter(
    private val catalogClient: OdcloudNpsCatalogClient,
    private val dataClient: OdcloudNpsDataClient,
    private val secrets: SecretReader,
    private val clock: Clock,
) : PensionHoldingsPort {
    override val source = PensionSource.ODCLOUD_ANNUAL

    @CircuitBreaker(name = "odcloud", fallbackMethod = "catalogUnavailable")
    override fun catalog(): List<PensionDataset> {
        // 키가 없으면 자료를 받을 수 없으므로 목록부터 건너뜀
        requireKey().wipe()
        val today = clock.instant().atZone(SEOUL).toLocalDate()
        return receive(catalogClient.docs(NAMESPACE)).paths.mapNotNull { (path, item) ->
            datasetOf(path, item.get.summary, today)
        }
    }

    @CircuitBreaker(name = "odcloud", fallbackMethod = "fetchUnavailable")
    override fun fetch(dataset: PensionDataset, fetchedAt: Instant): PensionHoldingsSnapshot {
        val key = requireKey()
        // 쓰고 나면 원본과 복사본을 모두 지움.
        // Retrofit에 넘기는 String은 불변이라 지울 수 없음
        val revealed = key.reveal()
        val rows =
            try {
                receive(dataClient.rows(dataset.datasetId, decoded(String(revealed)), 1, ALL_ROWS))
            } finally {
                revealed.fill(Char.MIN_VALUE)
                key.wipe()
            }
        val holdings = ranked(rows.data.mapNotNull(::holdingOf))
        // 빈 자료를 저장하면 그 데이터셋을 다시 받지 않게 되므로, 종목이 하나도 없으면 읽지 못한 것으로 봄
        if (holdings.isEmpty()) throw DisclosureUnavailableException("연간 보유 자료에서 종목을 읽지 못했습니다")
        return PensionHoldingsSnapshot(dataset, holdings, fetchedAt)
    }

    fun catalogUnavailable(cause: Throwable): List<PensionDataset> = throw unavailable(cause)

    fun fetchUnavailable(
        dataset: PensionDataset,
        fetchedAt: Instant,
        cause: Throwable,
    ): PensionHoldingsSnapshot = throw unavailable(cause)

    private fun requireKey() =
        secrets.read(SecretKey.shared(CredentialKind.ODCLOUD.secretName(CredentialFields.VALUE)))
            ?: throw SecretMissingException("공공데이터포털 키가 등록되어 있지 않습니다")

    private fun <T : Any> receive(call: Call<T>): T {
        val response =
            try {
                call.execute()
            } catch (e: IOException) {
                throw DisclosureUnavailableException("공공데이터포털에 연결하지 못했습니다(${e::class.simpleName})")
            }
        if (!response.isSuccessful)
            throw DisclosureUnavailableException("공공데이터포털이 자료를 주지 않았습니다: HTTP ${response.code()}")
        return response.body() ?: throw DisclosureUnavailableException("공공데이터포털 응답이 비어 있습니다")
    }

    // 기준일을 읽을 수 없는 경로는 버림
    private fun datasetOf(path: String, title: String, today: LocalDate): PensionDataset? {
        val asOf = asOfOf(title) ?: return null
        return try {
            PensionDataset(
                source = source,
                datasetId = path.substringAfterLast('/'),
                asOf = asOf,
                publishedOn = maxOf(asOf, today),
                title = title,
            )
        } catch (e: InvalidValueException) {
            null
        }
    }

    private fun asOfOf(title: String): LocalDate? {
        YEAR_END.find(title)?.let {
            return LocalDate.of(it.groupValues[1].toInt(), 12, 31)
        }
        val day = TRAILING_DAY.find(title)?.groupValues?.get(1) ?: return null
        return try {
            LocalDate.parse(day, DAY)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    // 회사 이름이나 평가액을 읽을 수 없는 줄은 버림
    private fun holdingOf(row: Map<String, Any?>): PensionHolding? {
        val name = row[NAME]?.toString()?.trim().orEmpty()
        val hundredMillions = numberOf(row, VALUATION_PREFIX) ?: return null
        if (name.isEmpty()) return null
        return PensionHolding(
            rank = 1,
            companyName = name,
            cusip = null,
            shares = null,
            valuation = Money.of(hundredMillions.multiply(HUNDRED_MILLION), Currency.KRW),
            weight = numberOf(row, WEIGHT_PREFIX)?.let { Percent.ofPercent(it.toPlainString()) },
            stake = numberOf(row, STAKE_PREFIX)?.let { Percent.ofPercent(it.toPlainString()) },
        )
    }

    private fun numberOf(row: Map<String, Any?>, prefix: String): BigDecimal? =
        row.entries
            .firstOrNull { it.key.startsWith(prefix) }
            ?.value
            ?.toString()
            ?.trim()
            ?.takeIf { NUMBER.matches(it) }
            ?.let(::BigDecimal)

    // 출처의 번호가 겹치거나 빠져 있어도 순위가 하나씩 매겨지도록 평가액이 큰 순으로 다시 매김
    private fun ranked(holdings: List<PensionHolding>): List<PensionHolding> =
        holdings
            .sortedByDescending { it.valuation.amount }
            .mapIndexed { index, holding -> holding.copy(rank = index + 1) }

    // 포털은 Encoding·Decoding 키 두 가지를 주는데 Retrofit이 다시 인코딩하므로 Decoding 키로 보냄.
    // URLDecoder는 `+`를 공백으로 바꾸므로 먼저 퍼센트 표기로 바꿈
    private fun decoded(key: String): String =
        if (PERCENT_ENCODED.containsMatchIn(key))
            URLDecoder.decode(key.replace("+", "%2B"), StandardCharsets.UTF_8)
        else key

    private fun unavailable(cause: Throwable): DomainException =
        cause as? DomainException
            ?: DisclosureUnavailableException("공공데이터포털에 연결하지 못했습니다(${cause::class.simpleName})")

    companion object {
        private const val NAMESPACE = "3070517/v1"

        // 한 데이터셋은 3,500행 안팎이라 한 번에 모두 받음
        private const val ALL_ROWS = 10_000
        private const val NAME = "종목명"
        private const val VALUATION_PREFIX = "평가액"
        private const val WEIGHT_PREFIX = "자산군 내 비중"
        private const val STAKE_PREFIX = "지분율"
        private val HUNDRED_MILLION = BigDecimal("100000000")
        private val YEAR_END = Regex("\\((\\d{4})년 말 기준\\)")
        private val TRAILING_DAY = Regex("_(\\d{8})$")
        private val NUMBER = Regex("-?\\d+(\\.\\d+)?")
        private val PERCENT_ENCODED = Regex("%[0-9A-Fa-f]{2}")
        private val DAY: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE
        private val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
    }
}
