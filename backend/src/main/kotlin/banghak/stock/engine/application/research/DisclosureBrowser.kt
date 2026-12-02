package banghak.stock.engine.application.research

import banghak.stock.core.domain.guardrail.UsFilingClassifier
import banghak.stock.core.domain.knowledge.DisclosureCorrection
import banghak.stock.core.domain.knowledge.DisclosureItem
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import banghak.stock.core.domain.knowledge.UsFiling
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.DisclosureStorePort
import banghak.stock.core.port.UsCompanyDirectoryStorePort
import banghak.stock.core.port.UsFilingPort
import banghak.stock.core.usecase.BrowseDisclosuresUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 종목의 공시 목록을 읽어 줌.
 * 국내는 공시 감시가 저장한 것을 읽고, 미국은 서랍을 연 종목만 그때 SEC에서 받아 10분 기억함.
 * 공시는 공용 자료라 사용자 범위가 없으며, 어떤 사용자가 어떤 종목을 봤는지는 남기지 않음.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class DisclosureBrowser(
    private val store: DisclosureStorePort,
    private val usFilings: UsFilingPort,
    private val usCompanies: UsCompanyDirectoryStorePort,
    private val clock: Clock,
) : BrowseDisclosuresUseCase {
    private val rememberedUs = ConcurrentHashMap<Symbol, Remembered>()

    override fun recent(symbol: Symbol, limit: Int): List<DisclosureItem> {
        val count = limit.coerceIn(1, MAX_LIMIT)
        return when (symbol.market) {
            Market.KR -> domestic(symbol, count)
            Market.US -> american(symbol).take(count)
        }
    }

    private fun domestic(symbol: Symbol, limit: Int): List<DisclosureItem> {
        val disclosures = store.ofStock(symbol.code, limit)
        // 한 공시를 고친 정정본이 여럿이면 가장 먼저 나온 것이 그 공시를 직접 고친 것임
        val correctionOf =
            store
                .correctionsOf(disclosures.map { it.entry.receiptNo })
                .sortedBy { it.entry.receiptNo }
                .groupBy { it.supersedes }
                .mapValues { it.value.first().entry }
        return disclosures.map { itemOf(it, correctionOf[it.entry.receiptNo]) }
    }

    // 받지 못한 것은 기억하지 않아 다음에 다시 시도함
    private fun american(symbol: Symbol): List<DisclosureItem> {
        val now = clock.instant()
        rememberedUs[symbol]
            ?.takeIf { Duration.between(it.at, now) < KEEP_US }
            ?.let {
                return it.items
            }
        // 회사 번호가 없는 종목(ETF 등)은 SEC에 물을 수 없음
        val cik = usCompanies.cikOf(symbol) ?: return emptyList()
        val items = usFilings.recent(cik).take(MAX_LIMIT).map { itemOf(it, cik) }
        rememberedUs[symbol] = Remembered(items, now)
        return items
    }

    private fun itemOf(disclosure: KrDisclosure, correction: KrDisclosureEntry?) =
        DisclosureItem(
            id = disclosure.entry.receiptNo,
            title = disclosure.entry.baseName,
            category = disclosure.category,
            receivedOn = disclosure.entry.receivedOn,
            firstSeenAt = disclosure.firstSeenAt,
            acceptedAt = null,
            isCorrection = disclosure.entry.isCorrection,
            correctedBy = correction?.let { DisclosureCorrection(it.receiptNo, it.receivedOn) },
            url = KrDisclosure.viewerUrlOf(disclosure.entry.receiptNo),
        )

    // SEC 제출 목록에는 어느 서류를 고친 것인지가 없어 정정 연결은 하지 않음
    private fun itemOf(filing: UsFiling, cik: String) =
        DisclosureItem(
            id = filing.accessionNo,
            title = filing.title,
            category = UsFilingClassifier.classify(filing),
            receivedOn = filing.filedOn,
            firstSeenAt = null,
            acceptedAt = filing.acceptedAt,
            isCorrection = filing.isAmendment,
            correctedBy = null,
            url = filing.urlOf(cik),
        )

    private class Remembered(val items: List<DisclosureItem>, val at: Instant)

    companion object {
        private const val MAX_LIMIT = 100
        private val KEEP_US: Duration = Duration.ofMinutes(10)
    }
}
