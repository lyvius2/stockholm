package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.guardrail.DisclosureClassifier
import banghak.stock.core.domain.knowledge.Corpus
import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.DocType
import banghak.stock.core.domain.knowledge.KnowledgeDocument
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import banghak.stock.core.domain.knowledge.SourceGrade
import banghak.stock.core.domain.knowledge.SymbolLink
import banghak.stock.core.domain.knowledge.SymbolLinkBasis
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.DisclosurePage
import banghak.stock.core.port.DisclosurePort
import banghak.stock.core.port.DisclosureStorePort
import banghak.stock.core.usecase.AnnounceUseCase
import banghak.stock.core.usecase.RegisterKnowledgeUseCase
import banghak.stock.core.usecase.WatchDisclosuresUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 어제·오늘 접수된 전체 회사의 공시를 살펴 처음 보는 것을 분류해 저장함.
 * 상장 종목의 공시는 제목만으로 지식 저장소에 등록해 종목별 최근 공시를 바로 찾을 수 있게 함(원문은 DisclosureBodyCollector가 뒤에 채움).
 * 자정을 넘긴 직후에도 전날 늦게 접수된 공시를 놓치지 않게 어제까지 함께 봄.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class DisclosureWatcher(
    private val source: DisclosurePort,
    private val store: DisclosureStorePort,
    private val library: RegisterKnowledgeUseCase,
    private val announcer: AnnounceUseCase,
    private val clock: Clock,
) : WatchDisclosuresUseCase {
    @Volatile private var lastSeen: Seen? = null
    @Volatile private var hasReclassified = false

    override fun watch() {
        reclassifyStoredOnce()
        val today = clock.instant().atZone(SEOUL).toLocalDate()
        val from = windowStart(today)
        try {
            val first = source.list(from, today, FIRST_PAGE)
            val seen = Seen(from, today, first.totalCount, first.entries.firstOrNull()?.receiptNo)
            // 기간 전체의 건수와 맨 위 공시가 지난번과 같으면 새 공시가 없다고 보고 나머지 쪽을 받지 않음
            if (seen == lastSeen) return
            recordOldestFirst(first, from, today)
            lastSeen = seen
        } catch (e: SecretMissingException) {
            // 최초 구동 마법사에서 DART 키를 넣기 전에는 조용히 건너뜀
        } catch (e: DisclosureUnavailableException) {
            log.warn("공시 목록을 받지 못했다: {}", e.message)
        }
    }

    // 규칙 표에 유형을 더하면 그 전에 미분류로 저장한 공시도 새 규칙을 따르게 함.
    // 규칙은 코드에 있어 데몬이 뜬 뒤 한 번만 하면 됨.
    // 이미 분류된 공시의 분류를 바꾸는 규칙 변경은 여기서 다루지 않으므로 마이그레이션으로 고칠 것.
    private fun reclassifyStoredOnce() {
        if (hasReclassified) return
        store
            .unclassified()
            .groupBy { DisclosureClassifier.classify(it.entry) }
            .filterKeys { it != DisclosureCategory.UNCLASSIFIED }
            .forEach { (category, disclosures) ->
                store.recategorize(disclosures.map { it.entry.receiptNo }, category)
            }
        hasReclassified = true
    }

    // 데몬이 며칠 꺼져 있었으면 마지막으로 받은 접수일부터 다시 살핌.
    // DART는 회사를 지정하지 않은 조회를 석 달까지만 받으므로 그 안으로 자름
    private fun windowStart(today: LocalDate): LocalDate {
        val yesterday = today.minusDays(1)
        val resumeFrom = store.latestReceivedOn() ?: return yesterday
        return maxOf(minOf(resumeFrom, yesterday), today.minusDays(MAX_WINDOW_DAYS))
    }

    // DART는 최신 공시를 앞쪽에 주므로 마지막 쪽(가장 오래된 공시)부터 받아 쪽마다 바로 기록함.
    // 원본이 정정본보다 먼저 저장되고, 도중에 끊겨도 받은 만큼은 남아 다음 감시의 구간이 줄어듦
    private fun recordOldestFirst(first: DisclosurePage, from: LocalDate, to: LocalDate) {
        (first.totalPages downTo FIRST_PAGE + 1).forEach {
            recordNew(source.list(from, to, it).entries)
        }
        recordNew(first.entries)
    }

    private fun recordNew(entries: List<KrDisclosureEntry>) {
        val known = store.known(entries.map { it.receiptNo })
        // 한 쪽 안에서도 원본이 정정본보다 먼저 저장되도록 접수번호 순으로 기록함
        entries
            .filter { it.receiptNo !in known }
            .distinctBy { it.receiptNo }
            .sortedBy { it.receiptNo }
            .forEach(::record)
    }

    private fun record(entry: KrDisclosureEntry) {
        val disclosure =
            KrDisclosure(
                entry = entry,
                category = DisclosureClassifier.classify(entry),
                firstSeenAt = clock.instant(),
                supersedes = if (entry.isCorrection) originalOf(entry) else null,
            )
        // 문서 등록을 먼저 하면 중간에 멈춰도 다음 감시에서 둘 다 다시 기록됨(문서 식별자가 접수번호에서 정해져 겹치지 않음)
        entry.symbol?.let { library.register(documentOf(disclosure, it)) }
        store.save(disclosure)
        announcer.disclosed(disclosure)
    }

    /**
     * 같은 회사가 같은 이름으로 먼저 낸 원본이 하나뿐일 때만 정정 대상을 정함.
     * 그 원본을 이미 고친 정정본이 있으면 가장 나중의 정정본을 대상으로 해, 지난 정정본도 검색에서 빠지게 함.
     * 공급계약처럼 같은 이름의 원본이 여럿이면 어느 것을 고친 것인지 목록만으로는 알 수 없고, 잘못 이으면 멀쩡한 공시가 검색에서 빠지므로 잇지 않음.
     */
    private fun originalOf(correction: KrDisclosureEntry): String? {
        val earlier =
            store
                .ofCorp(correction.corpCode)
                .map { it.entry }
                .filter {
                    it.baseName == correction.baseName && it.receiptNo < correction.receiptNo
                }
        if (earlier.count { !it.isCorrection } != 1) return null
        return earlier.maxOf { it.receiptNo }
    }

    private fun documentOf(disclosure: KrDisclosure, symbol: Symbol): KnowledgeDocument {
        val entry = disclosure.entry
        return KnowledgeDocument(
            id = KrDisclosure.documentIdOf(entry.receiptNo),
            corpus = Corpus.Public,
            docType = DocType.KR_DISCLOSURE,
            grade = SourceGrade.S,
            source = SOURCE,
            title = "${entry.corpName} ${entry.reportName.replace(WHITESPACE, " ").trim()}",
            text = KrDisclosure.summaryLineOf(entry),
            // DART는 접수 날짜만 주므로 발행 시각은 그날의 시작으로 둠
            publishedAt = entry.receivedOn.atStartOfDay(SEOUL).toInstant(),
            firstSeenAt = disclosure.firstSeenAt,
            url = KrDisclosure.viewerUrlOf(entry.receiptNo),
            links = listOf(SymbolLink(symbol, SymbolLinkBasis.ISSUER)),
            supersedes = disclosure.supersedes?.let(KrDisclosure::documentIdOf),
        )
    }

    private data class Seen(
        val from: LocalDate,
        val to: LocalDate,
        val totalCount: Int,
        val newestReceiptNo: String?,
    )

    companion object {
        const val SOURCE = "dart"
        private const val FIRST_PAGE = 1
        private const val MAX_WINDOW_DAYS = 80L
        private val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
        private val WHITESPACE = Regex("\\s+")
        private val log = LoggerFactory.getLogger(DisclosureWatcher::class.java)
    }
}
