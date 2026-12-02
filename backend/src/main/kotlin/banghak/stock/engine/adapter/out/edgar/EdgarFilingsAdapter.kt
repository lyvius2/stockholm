package banghak.stock.engine.adapter.out.edgar

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.knowledge.UsFiling
import banghak.stock.core.port.UsFilingPort
import banghak.stock.shared.config.RuntimeProfiles
import banghak.stock.shared.util.CallPacer
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component

/**
 * 한 회사의 SEC 제출 목록에서 최근 서류를 읽음.
 * 목록은 열마다 배열이고 같은 자리의 값끼리 한 제출이며, 최신 것이 앞에 옴(최근 1,000건).
 * SEC는 연락처가 든 User-Agent를 요구하고 초당 10회 한도가 있어 호출 사이를 띄움.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class EdgarFilingsAdapter(
    private val submissions: EdgarSubmissionsClient,
    private val userAgent: EdgarUserAgent,
) : UsFilingPort {
    private val pacer = CallPacer(MIN_INTERVAL)

    @CircuitBreaker(name = "edgar", fallbackMethod = "recentUnavailable")
    override fun recent(cik: String): List<UsFiling> {
        val agent = userAgent.value()
        pacer.await()
        val response =
            try {
                submissions.submissions(agent, cik).execute()
            } catch (e: IOException) {
                throw DisclosureUnavailableException("SEC에 연결하지 못했습니다(${e::class.simpleName})")
            }
        if (!response.isSuccessful)
            throw DisclosureUnavailableException("SEC가 자료를 주지 않았습니다: HTTP ${response.code()}")
        val recent =
            response.body()?.filings?.recent
                ?: throw DisclosureUnavailableException("SEC 응답이 비어 있습니다")
        return recent.accessionNumber.indices.mapNotNull { filingOf(recent, it) }
    }

    fun recentUnavailable(cik: String, cause: Throwable): List<UsFiling> =
        throw (cause as? DomainException
            ?: DisclosureUnavailableException("SEC에 연결하지 못했습니다(${cause::class.simpleName})"))

    // 제출일을 읽을 수 없는 줄은 버림
    private fun filingOf(recent: EdgarSubmissions.Recent, index: Int): UsFiling? {
        val form = recent.form.getOrNull(index)?.trim().orEmpty()
        if (form.isEmpty()) return null
        return try {
            UsFiling(
                accessionNo = recent.accessionNumber[index],
                form = form,
                items =
                    recent.items
                        .getOrNull(index)
                        .orEmpty()
                        .split(',')
                        .map { it.trim() }
                        .filter {
                            it.isNotEmpty()
                        },
                filedOn = LocalDate.parse(recent.filingDate[index]),
                acceptedAt = recent.acceptanceDateTime.getOrNull(index)?.let(::instantOf),
                primaryDocument = recent.primaryDocument.getOrNull(index).orEmpty(),
            )
        } catch (e: DateTimeParseException) {
            null
        } catch (e: IndexOutOfBoundsException) {
            null
        }
    }

    private fun instantOf(text: String): Instant? =
        try {
            Instant.parse(text)
        } catch (e: DateTimeParseException) {
            null
        }

    companion object {
        private val MIN_INTERVAL: Duration = Duration.ofMillis(250)
    }
}
