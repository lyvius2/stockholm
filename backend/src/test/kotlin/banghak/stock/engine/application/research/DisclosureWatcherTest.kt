package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.DocType
import banghak.stock.core.domain.knowledge.DocumentId
import banghak.stock.core.domain.knowledge.KnowledgeDocument
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import banghak.stock.core.domain.knowledge.SymbolLink
import banghak.stock.core.domain.knowledge.SymbolLinkBasis
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.DisclosurePage
import banghak.stock.core.port.DisclosurePort
import banghak.stock.core.port.DisclosureStorePort
import banghak.stock.core.usecase.RegisterKnowledgeUseCase
import banghak.stock.support.MutableClock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class DisclosureWatcherTest {
    // 한국 시간 2026-12-01 10:00
    private val clock = MutableClock(Instant.parse("2026-12-01T01:00:00Z"))
    private val today = LocalDate.of(2026, 12, 1)
    private val samsung = Symbol(Market.KR, "005930")
    private val source = ScriptedDisclosures()
    private val store = MemoryDisclosureStore()
    private val registered = mutableListOf<KnowledgeDocument>()
    private val library =
        object : RegisterKnowledgeUseCase {
            override fun register(document: KnowledgeDocument) {
                registered += document
            }

            override fun purgeSource(source: String) = Unit
        }
    private val watcher = DisclosureWatcher(source, store, library, clock)

    @Test
    @DisplayName("어제부터 오늘까지를 묻고, 처음 보는 공시를 분류해 저장하며 처음 본 시각을 지금으로 적음")
    fun recordsNewDisclosures() {
        source.entries =
            listOf(entry("20261201000001", "유상증자결정"), entry("20261201000002", "사업보고서 (2025.12)"))

        watcher.watch()

        assertThat(source.requests.first()).isEqualTo(Triple(today.minusDays(1), today, 1))
        assertThat(store.saved.values.map { it.category })
            .containsExactly(DisclosureCategory.BAD, DisclosureCategory.FINANCIAL)
        assertThat(store.saved.values).allMatch { it.firstSeenAt == clock.instant() }
    }

    @Test
    @DisplayName("규칙 표가 늘기 전에 미분류로 저장한 공시는 데몬이 뜬 뒤 첫 감시에서 새 규칙으로 다시 분류되고, 여전히 모르는 유형은 미분류로 남음")
    fun reclassifiesStoredUnclassifiedOnce() {
        listOf(entry("20261130000001", "주식등의대량보유상황보고서(일반)"), entry("20261130000002", "대표이사변경"))
            .forEach {
                store.save(KrDisclosure(it, DisclosureCategory.UNCLASSIFIED, clock.instant()))
            }

        watcher.watch()

        assertThat(store.saved.values.map { it.category })
            .containsExactly(DisclosureCategory.OWNERSHIP, DisclosureCategory.UNCLASSIFIED)
    }

    @Test
    @DisplayName("오늘은 한국 날짜로 정함: UTC로는 아직 전날인 한국 시간 새벽에도 한국의 오늘까지 물음")
    fun usesKoreanDate() {
        // 한국 시간 2026-12-02 01:00 = UTC 2026-12-01 16:00
        clock.moveTo(Instant.parse("2026-12-01T16:00:00Z"))

        watcher.watch()

        assertThat(source.requests.first()).isEqualTo(Triple(today, today.plusDays(1), 1))
    }

    @Test
    @DisplayName("상장 종목의 공시는 제출 주체로 이어 공시 문서로 등록하고, 비상장 법인의 공시는 저장만 함")
    fun registersListedDisclosuresOnly() {
        source.entries =
            listOf(
                entry("20261201000001", "주요사항보고서              (유상증자결정)"),
                entry("20261201000002", "감사보고서", symbol = null),
            )

        watcher.watch()

        val document = registered.single()
        assertThat(document.id).isEqualTo(DocumentId("dart_20261201000001"))
        assertThat(document.docType).isEqualTo(DocType.KR_DISCLOSURE)
        assertThat(document.title).isEqualTo("삼성전자 주요사항보고서 (유상증자결정)")
        assertThat(document.links).containsExactly(SymbolLink(samsung, SymbolLinkBasis.ISSUER))
        assertThat(document.url).endsWith("rcpNo=20261201000001")
        assertThat(document.publishedAt).isEqualTo(Instant.parse("2026-11-30T15:00:00Z"))
        assertThat(store.saved).hasSize(2)
    }

    @Test
    @DisplayName("전체 건수가 지난번과 같으면 첫 쪽만 받고, 달라지면 모든 쪽을 받아 새 공시만 기록함")
    fun fetchesAllPagesOnlyWhenCountChanges() {
        source.pageSize = 2
        source.entries = (1..5).map { entry("2026120100000$it", "기타경영사항") }
        watcher.watch()
        assertThat(source.requests.map { it.third }).containsExactly(1, 3, 2)

        source.requests.clear()
        watcher.watch()
        assertThat(source.requests.map { it.third }).containsExactly(1)

        source.requests.clear()
        clock.advance(Duration.ofMinutes(10))
        source.entries = source.entries + entry("20261201000006", "기타경영사항")
        watcher.watch()

        assertThat(source.requests.map { it.third }).containsExactly(1, 3, 2)
        assertThat(store.saved).hasSize(6)
        assertThat(store.saved.getValue("20261201000006").firstSeenAt).isEqualTo(clock.instant())
        assertThat(store.saved.getValue("20261201000001").firstSeenAt)
            .isEqualTo(clock.instant().minus(Duration.ofMinutes(10)))
    }

    @Test
    @DisplayName("정정 공시는 같은 회사가 같은 이름으로 낸 바로 앞 공시를 정정 대상으로 잇고, 문서에도 이음")
    fun linksCorrectionToOriginal() {
        source.entries =
            listOf(
                entry("20261201000003", "[기재정정]유상증자결정"),
                entry("20261201000001", "유상증자결정"),
                entry("20261201000002", "유상증자결정", corpCode = "99999999"),
            )

        watcher.watch()

        assertThat(store.saved.getValue("20261201000003").supersedes).isEqualTo("20261201000001")
        assertThat(registered.last().supersedes).isEqualTo(DocumentId("dart_20261201000001"))
        assertThat(store.saved.getValue("20261201000001").supersedes).isNull()
    }

    @Test
    @DisplayName("같은 이름의 앞선 공시가 둘 이상이면 어느 것을 고친 것인지 알 수 없으므로 정정 대상으로 잇지 않음")
    fun ambiguousCorrectionIsNotLinked() {
        source.entries =
            listOf(
                entry("20261201000001", "단일판매ㆍ공급계약체결"),
                entry("20261201000002", "단일판매ㆍ공급계약체결"),
                entry("20261201000003", "[기재정정]단일판매ㆍ공급계약체결"),
            )

        watcher.watch()

        assertThat(store.saved.getValue("20261201000003").supersedes).isNull()
        assertThat(registered.last().supersedes).isNull()
    }

    @Test
    @DisplayName("정정본을 다시 고친 공시는 가장 나중의 정정본을 정정 대상으로 이어, 지난 정정본도 낡은 판본이 되게 함")
    fun correctionOfCorrectionChains() {
        source.entries =
            listOf(
                entry("20261201000001", "유상증자결정"),
                entry("20261201000002", "[기재정정]유상증자결정"),
                entry("20261201000003", "[기재정정]유상증자결정"),
            )

        watcher.watch()

        assertThat(store.saved.getValue("20261201000002").supersedes).isEqualTo("20261201000001")
        assertThat(store.saved.getValue("20261201000003").supersedes).isEqualTo("20261201000002")
    }

    @Test
    @DisplayName("여러 쪽을 받다 끊기면 먼저 받은 오래된 쪽은 남고, 원본이 든 오래된 쪽이 정정본이 든 새 쪽보다 먼저 기록됨")
    fun recordsOldestPagesFirstAndKeepsProgress() {
        source.pageSize = 1
        source.entries =
            listOf(
                entry("20261201000003", "[기재정정]유상증자결정"),
                entry("20261201000002", "기타경영사항"),
                entry("20261201000001", "유상증자결정"),
            )
        source.failingPage = 2
        watcher.watch()
        assertThat(store.saved.keys).containsExactly("20261201000001")

        source.failingPage = null
        watcher.watch()
        assertThat(store.saved.getValue("20261201000003").supersedes).isEqualTo("20261201000001")
    }

    @Test
    @DisplayName("저장된 접수일이 오늘보다 늦어도(시계가 되돌아간 경우) 어제부터 살핌")
    fun futureStoredDayFallsBackToYesterday() {
        source.entries = listOf(entry("20261201000001", "기타경영사항"))
        watcher.watch()
        source.requests.clear()

        clock.moveTo(Instant.parse("2026-11-20T01:00:00Z"))
        watcher.watch()

        assertThat(source.requests.first())
            .isEqualTo(Triple(LocalDate.of(2026, 11, 19), LocalDate.of(2026, 11, 20), 1))
    }

    @Test
    @DisplayName("며칠 꺼져 있다 켜지면 마지막으로 받은 접수일부터 다시 살피되, 석 달 제한 안쪽인 80일 전까지만 거슬러 감")
    fun resumesFromLastReceivedDay() {
        source.entries = listOf(entry("20261201000001", "기타경영사항"))
        watcher.watch()
        source.requests.clear()

        clock.advance(Duration.ofDays(4))
        watcher.watch()
        assertThat(source.requests.first()).isEqualTo(Triple(today, today.plusDays(4), 1))

        source.requests.clear()
        clock.advance(Duration.ofDays(200))
        watcher.watch()
        assertThat(source.requests.first())
            .isEqualTo(Triple(today.plusDays(124), today.plusDays(204), 1))
    }

    @Test
    @DisplayName("전체 건수가 같아도 맨 위 공시가 바뀌었으면 모든 쪽을 다시 받음")
    fun refetchesWhenNewestChangesAtSameCount() {
        source.entries =
            listOf(entry("20261201000002", "기타경영사항"), entry("20261201000001", "기타경영사항"))
        watcher.watch()

        source.entries =
            listOf(entry("20261201000003", "기타경영사항"), entry("20261201000002", "기타경영사항"))
        watcher.watch()

        assertThat(store.saved.keys).contains("20261201000003")
    }

    @Test
    @DisplayName("도중에 받지 못하면 아무것도 건너뛰었다고 적지 않아 다음 감시에서 다시 모두 받고, 키가 없으면 조용히 건너뜀")
    fun retriesAfterFailure() {
        source.pageSize = 2
        source.entries = (1..3).map { entry("2026120100000$it", "기타경영사항") }
        source.failingPage = 2
        watcher.watch()
        assertThat(store.saved).isEmpty()

        source.failingPage = null
        source.requests.clear()
        watcher.watch()
        assertThat(source.requests.map { it.third }).containsExactly(1, 2)
        assertThat(store.saved).hasSize(3)

        source.isKeyMissing = true
        watcher.watch()
        assertThat(store.saved).hasSize(3)
    }

    private fun entry(
        receiptNo: String,
        reportName: String,
        symbol: Symbol? = samsung,
        corpCode: String = "00126380",
    ) = KrDisclosureEntry(receiptNo, corpCode, "삼성전자", symbol, reportName, "삼성전자", today, "유")

    private class ScriptedDisclosures : DisclosurePort {
        var entries: List<KrDisclosureEntry> = emptyList()
        var pageSize = 100
        var failingPage: Int? = null
        var isKeyMissing = false
        val requests = mutableListOf<Triple<LocalDate, LocalDate, Int>>()

        override fun list(from: LocalDate, to: LocalDate, page: Int): DisclosurePage {
            if (isKeyMissing) throw SecretMissingException("DART 키가 등록되어 있지 않습니다")
            requests += Triple(from, to, page)
            if (page == failingPage) throw DisclosureUnavailableException("DART가 점검 중입니다")
            val pages = entries.chunked(pageSize)
            return DisclosurePage(
                pages.getOrElse(page - 1) { emptyList() },
                entries.size,
                pages.size,
            )
        }
    }

    private class MemoryDisclosureStore : DisclosureStorePort {
        val saved = sortedMapOf<String, KrDisclosure>()

        override fun known(receiptNos: Collection<String>): Set<String> =
            receiptNos.filter { it in saved }.toSet()

        override fun save(disclosure: KrDisclosure) {
            saved.putIfAbsent(disclosure.entry.receiptNo, disclosure)
        }

        override fun latestReceivedOn(): LocalDate? =
            saved.values.maxOfOrNull { it.entry.receivedOn }

        override fun ofCorp(corpCode: String): List<KrDisclosure> =
            saved.values.filter { it.entry.corpCode == corpCode }

        override fun unclassified(): List<KrDisclosure> =
            saved.values.filter { it.category == DisclosureCategory.UNCLASSIFIED }

        override fun recategorize(receiptNos: Collection<String>, category: DisclosureCategory) {
            receiptNos.forEach {
                saved.computeIfPresent(it) { _, old -> old.copy(category = category) }
            }
        }
    }
}
