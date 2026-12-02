package banghak.stock.engine.adapter.out.krx

import banghak.stock.core.domain.account.CredentialFields
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.market.KrxBoard
import banghak.stock.core.domain.market.KrxEtfDaily
import banghak.stock.core.domain.market.KrxIndexDaily
import banghak.stock.core.domain.market.KrxIndexFamily
import banghak.stock.core.domain.market.KrxStockDaily
import banghak.stock.core.port.KrxDailyPort
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.shared.config.RuntimeProfiles
import banghak.stock.shared.util.CallPacer
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.io.IOException
import java.math.BigDecimal
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call

/**
 * KRX Open API 호출 설정.
 *
 * @property minInterval 호출 사이에 두는 최소 간격. KRX는 한도를 공개하지 않아 초당 한 번을 넘지 않게 함
 */
@ConfigurationProperties("stockholm.krx")
data class KrxProperties(val minInterval: Duration = Duration.ofSeconds(1))

/**
 * KRX Open API의 일별 확정치를 읽음.
 * 값은 전부 문자열이고 결측은 빈 문자열로 옴(명세서의 `-`도 결측으로 받아 줌).
 * 종목코드 필드(`ISU_CD`)는 일별매매·ETF에서 6자리 단축코드임.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class KrxDailyAdapter(
    private val client: KrxDailyTradeClient,
    private val secrets: SecretReader,
    private val properties: KrxProperties,
) : KrxDailyPort {
    private val pacer = CallPacer(properties.minInterval)

    @CircuitBreaker(name = "krx", fallbackMethod = "stocksUnavailable")
    override fun stocks(board: KrxBoard, day: LocalDate): List<KrxStockDaily> {
        val service =
            if (board == KrxBoard.KOSPI) KrxService.KOSPI_DAILY else KrxService.KOSDAQ_DAILY
        return rowsOf(
                receive(
                    service,
                    client.daily(authKey(), service.group, service.path, requestOf(day)),
                )
            )
            .map { row ->
                KrxStockDaily(
                    code = row.text("ISU_CD"),
                    day = day,
                    open = row.number("TDD_OPNPRC"),
                    high = row.number("TDD_HGPRC"),
                    low = row.number("TDD_LWPRC"),
                    close = row.number("TDD_CLSPRC"),
                    volume = row.number("ACC_TRDVOL"),
                    tradedValue = row.number("ACC_TRDVAL"),
                    marketCap = row.number("MKTCAP"),
                    listedShares = row.number("LIST_SHRS"),
                )
            }
    }

    @CircuitBreaker(name = "krx", fallbackMethod = "etfsUnavailable")
    override fun etfs(day: LocalDate): List<KrxEtfDaily> =
        rowsOf(
                receive(
                    KrxService.ETF_DAILY,
                    client.daily(
                        authKey(),
                        KrxService.ETF_DAILY.group,
                        KrxService.ETF_DAILY.path,
                        requestOf(day),
                    ),
                )
            )
            .map { row ->
                KrxEtfDaily(
                    code = row.text("ISU_CD"),
                    day = day,
                    close = row.number("TDD_CLSPRC"),
                    nav = row.number("NAV"),
                    netAssets = row.number("INVSTASST_NETASST_TOTAMT"),
                    indexName = row.text("IDX_IND_NM").ifBlank { null },
                    indexClose = row.number("OBJ_STKPRC_IDX"),
                    indexChangeRate = row.number("FLUC_RT_IDX"),
                )
            }

    @CircuitBreaker(name = "krx", fallbackMethod = "indexesUnavailable")
    override fun indexes(family: KrxIndexFamily, day: LocalDate): List<KrxIndexDaily> {
        val service =
            when (family) {
                KrxIndexFamily.KOSPI -> KrxService.KOSPI_INDEX
                KrxIndexFamily.KOSDAQ -> KrxService.KOSDAQ_INDEX
                KrxIndexFamily.KRX -> KrxService.KRX_INDEX
            }
        return rowsOf(
                receive(
                    service,
                    client.daily(authKey(), service.group, service.path, requestOf(day)),
                )
            )
            .map { row ->
                KrxIndexDaily(
                    indexClass = row.text("IDX_CLSS"),
                    name = row.text("IDX_NM"),
                    day = day,
                    open = row.number("OPNPRC_IDX"),
                    high = row.number("HGPRC_IDX"),
                    low = row.number("LWPRC_IDX"),
                    close = row.number("CLSPRC_IDX"),
                    volume = row.number("ACC_TRDVOL"),
                    tradedValue = row.number("ACC_TRDVAL"),
                    marketCap = row.number("MKTCAP"),
                )
            }
    }

    fun stocksUnavailable(board: KrxBoard, day: LocalDate, cause: Throwable): List<KrxStockDaily> =
        throw unavailable(cause)

    fun etfsUnavailable(day: LocalDate, cause: Throwable): List<KrxEtfDaily> =
        throw unavailable(cause)

    fun indexesUnavailable(
        family: KrxIndexFamily,
        day: LocalDate,
        cause: Throwable,
    ): List<KrxIndexDaily> = throw unavailable(cause)

    private fun authKey(): String {
        val key =
            secrets.read(SecretKey.shared(CredentialKind.KRX.secretName(CredentialFields.VALUE)))
                ?: throw SecretMissingException("KRX 키가 등록되어 있지 않습니다")
        // Retrofit에 넘기는 String은 불변이라 지울 수 없어 원본만 지움
        val revealed = key.reveal()
        try {
            return String(revealed)
        } finally {
            revealed.fill(Char.MIN_VALUE)
            key.wipe()
        }
    }

    private fun requestOf(day: LocalDate) = KrxDailyRequest(day.format(BAS_DD))

    private fun receive(service: KrxService, call: Call<KrxOutBlock>): KrxOutBlock {
        pacer.await()
        val response =
            try {
                call.execute()
            } catch (e: IOException) {
                throw MarketDataUnavailableException("KRX에 연결하지 못했습니다(${e::class.simpleName})")
            }
        if (!response.isSuccessful)
            throw MarketDataUnavailableException(
                "KRX가 ${service.label}을(를) 주지 않았습니다: HTTP ${response.code()}"
            )
        return response.body() ?: throw MarketDataUnavailableException("KRX 응답이 비어 있습니다")
    }

    // 종목코드나 지수 이름이 빈 줄은 쓸 수 없으므로 버림
    private fun rowsOf(block: KrxOutBlock): List<Map<String, String>> =
        block.rows.filter { it.text("ISU_CD").isNotBlank() || it.text("IDX_NM").isNotBlank() }

    private fun unavailable(cause: Throwable): DomainException =
        cause as? DomainException
            ?: MarketDataUnavailableException("KRX에 연결하지 못했습니다(${cause::class.simpleName})")

    private fun Map<String, String>.text(field: String): String = this[field].orEmpty().trim()

    private fun Map<String, String>.number(field: String): BigDecimal? {
        val value = text(field).replace(",", "")
        if (value.isEmpty() || value == MISSING) return null
        return value.toBigDecimalOrNull()
    }

    companion object {
        private const val MISSING = "-"
        private val BAS_DD: DateTimeFormatter = DateTimeFormatter.BASIC_ISO_DATE
    }
}
