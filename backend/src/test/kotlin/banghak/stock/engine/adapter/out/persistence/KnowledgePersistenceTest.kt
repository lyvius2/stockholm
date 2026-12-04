package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.knowledge.BodyStatus
import banghak.stock.core.domain.knowledge.Corpus
import banghak.stock.core.domain.knowledge.DisclosureBodyRule
import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.DocumentId
import banghak.stock.core.domain.knowledge.KrCorp
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import banghak.stock.core.domain.knowledge.UsCompany
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.BodyBacklogQuery
import banghak.stock.core.port.CorpDirectoryStorePort
import banghak.stock.core.port.DisclosureStorePort
import banghak.stock.core.port.KnowledgeDocumentStorePort
import banghak.stock.core.port.UsCompanyDirectoryStorePort
import banghak.stock.support.EngineDatabaseTest
import banghak.stock.support.fakes.KnowledgeFixtures.news
import banghak.stock.support.fakes.KnowledgeFixtures.seenAt
import banghak.stock.support.fakes.KnowledgeFixtures.walter
import com.zaxxer.hikari.HikariDataSource
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate

/** 지식 문서 원문과 색인 상태가 SQLite에 설계대로 남음. */
class KnowledgePersistenceTest : EngineDatabaseTest() {
    @Autowired private lateinit var store: KnowledgeDocumentStorePort
    @Autowired private lateinit var disclosures: DisclosureStorePort
    @Autowired private lateinit var corps: CorpDirectoryStorePort
    @Autowired private lateinit var usCompanies: UsCompanyDirectoryStorePort
    @Autowired private lateinit var engineWriteDataSource: HikariDataSource

    private val write by lazy { JdbcTemplate(engineWriteDataSource) }

    @BeforeEach
    fun clearTables() {
        write.update("delete from knowledge_document")
    }

    @Test
    @DisplayName("저장한 문서는 종목 연결·정정 대상·소유 범위까지 그대로 읽히고, 같은 식별자로 다시 저장해도 바뀌지 않음")
    fun roundTripAndIdempotentSave() {
        val original = news("d1")
        val correction =
            news("d2", supersedes = "d1", corpus = Corpus.Personal(walter))
                .copy(isBackfilled = true)
        store.save(original)
        store.save(correction)
        store.save(original.copy(title = "바뀐 제목"))

        assertThat(store.find(DocumentId("d1"))).isEqualTo(original)
        assertThat(store.find(DocumentId("d2"))).isEqualTo(correction)
        assertThat(store.find(DocumentId("none"))).isNull()
    }

    @Test
    @DisplayName("저장하면 색인 대기가 되고, 색인됨으로 표시하면 대기에서 빠지며, 되돌리면 다시 대기가 됨")
    fun pendingLifecycle() {
        listOf("d2", "d1", "d3").forEach { store.save(news(it)) }
        assertThat(store.pending(2).map { it.id.value }).containsExactly("d1", "d2")

        store.markIndexed(listOf(DocumentId("d1"), DocumentId("d2")), seenAt)
        assertThat(store.pending(10).map { it.id.value }).containsExactly("d3")
        assertThat(store.indexedCount()).isEqualTo(2)

        store.resetIndexed()
        assertThat(store.pending(10)).hasSize(3)
        assertThat(store.indexedCount()).isZero()
    }

    @Test
    @DisplayName("출처 단위 삭제는 공용 문서만 지우고 종목 연결과 색인 상태도 함께 지워짐")
    fun deleteBySourceCascades() {
        store.save(news("naver1", source = "naver"))
        store.save(news("mine", source = "naver", corpus = Corpus.Personal(walter)))
        store.save(news("family", source = "naver", corpus = Corpus.Family))
        store.save(news("rss1"))

        store.deleteBySource("naver")

        assertThat(store.find(DocumentId("naver1"))).isNull()
        assertThat(store.find(DocumentId("mine"))).isNotNull()
        assertThat(store.find(DocumentId("family"))).isNotNull()
        assertThat(count("knowledge_symbol")).isEqualTo(3)
        assertThat(count("index_status")).isEqualTo(3)
    }

    @Test
    @DisplayName("개인 범위인데 주인이 없는 행은 DB가 거부함")
    fun personalRowRequiresOwner() {
        assertThatThrownBy {
                write.update(
                    "insert into knowledge_document (document_id, scope, doc_type, grade, source, title, " +
                        "published_at, first_seen_at, content_hash, created_at) " +
                        "values ('x', 'USER', 'NEWS', 'N', 'rss', 't', '2026-12-01T00:00:00Z', '2026-12-01T00:00:00Z', 'h', '2026-12-01T00:00:00Z')"
                )
            }
            .isInstanceOf(org.springframework.dao.DataAccessException::class.java)
    }

    @Test
    @DisplayName("공용 문서의 본문을 바꾸면 처음 수집한 시각·종목 연결은 그대로 두고 다시 색인 대기가 되며, 개인 문서와 없는 문서는 건드리지 않음")
    fun replaceTextRequeues() {
        val original = news("d1")
        val mine = news("mine", corpus = Corpus.Personal(walter))
        store.save(original)
        store.save(mine)
        store.markIndexed(listOf(DocumentId("d1"), DocumentId("mine")), seenAt)

        store.replaceText(DocumentId("d1"), "새 본문")
        store.replaceText(DocumentId("mine"), "남이 바꾼 본문")
        store.replaceText(DocumentId("none"), "없는 문서")

        assertThat(store.find(DocumentId("d1"))).isEqualTo(original.copy(text = "새 본문"))
        assertThat(store.find(DocumentId("mine"))).isEqualTo(mine)
        assertThat(store.pending(10).map { it.id.value }).containsExactly("d1")
        assertThat(count("knowledge_document")).isEqualTo(2)
    }

    @Test
    @DisplayName("원문을 받을 공시는 상장 종목의 해당 분류 중 받아 보지 않은 것과 다시 받을 때가 된 실패분이며, 최근 접수순임")
    fun bodyBacklog() {
        write.update("delete from kr_disclosure")
        val base =
            KrDisclosure(
                KrDisclosureEntry(
                    "20261201000001",
                    "00126380",
                    "삼성전자",
                    Symbol(Market.KR, "005930"),
                    "주식소각결정",
                    "삼성전자",
                    LocalDate.of(2026, 12, 1),
                    "",
                ),
                DisclosureCategory.GOOD,
                seenAt,
            )
        fun numbered(n: Int) = base.copy(entry = base.entry.copy(receiptNo = "2026120100000$n"))
        (1..5).forEach { disclosures.save(numbered(it)) }
        disclosures.save(numbered(6).copy(category = DisclosureCategory.NOTICE))
        disclosures.save(numbered(7).let { it.copy(entry = it.entry.copy(symbol = null)) })
        val query = BodyBacklogQuery(setOf(DisclosureCategory.GOOD), seenAt, 10)

        disclosures.recordBody("20261201000005", BodyStatus.DONE, seenAt)
        disclosures.recordBody("20261201000004", BodyStatus.MISSING, seenAt)
        // 정확히 다시 받을 시각에 실패한 것은 아직 고르지 않고, 그보다 1초 앞서 실패한 것은 고름
        disclosures.recordBody("20261201000003", BodyStatus.FAILED, seenAt)
        disclosures.recordBody("20261201000002", BodyStatus.FAILED, seenAt.minusSeconds(1))

        assertThat(disclosures.awaitingBody(query).map { it.entry.receiptNo })
            .containsExactly("20261201000002", "20261201000001")
        assertThat(disclosures.awaitingBody(query.copy(limit = 1)).map { it.entry.receiptNo })
            .containsExactly("20261201000002")

        repeat(DisclosureBodyRule.MAX_ATTEMPTS - 1) {
            disclosures.recordBody("20261201000002", BodyStatus.FAILED, seenAt.minusSeconds(1))
        }
        assertThat(disclosures.awaitingBody(query).map { it.entry.receiptNo })
            .containsExactly("20261201000001")
    }

    @Test
    @DisplayName("공시는 분류·정정 대상·처음 본 시각까지 그대로 읽히고, 같은 접수번호를 다시 저장해도 바뀌지 않음")
    fun disclosureRoundTrip() {
        write.update("delete from kr_disclosure")
        val entry =
            KrDisclosureEntry(
                "20261201000002",
                "00126380",
                "삼성전자",
                Symbol(Market.KR, "005930"),
                "[기재정정]유상증자결정              ",
                "삼성전자",
                LocalDate.of(2026, 12, 1),
                "유",
            )
        val disclosure = KrDisclosure(entry, DisclosureCategory.BAD, seenAt, "20261201000001")
        val unlisted =
            disclosure.copy(entry = entry.copy(receiptNo = "20261201000003", symbol = null))
        disclosures.save(disclosure)
        disclosures.save(unlisted)
        disclosures.save(disclosure.copy(category = DisclosureCategory.NOTICE))

        assertThat(disclosures.ofCorp("00126380")).containsExactly(disclosure, unlisted)
        assertThat(disclosures.ofCorp("99999999")).isEmpty()
        assertThat(disclosures.unclassified()).isEmpty()
        assertThat(disclosures.ofStock("005930", 10)).containsExactly(disclosure)
        assertThat(disclosures.ofStock("005930", 10).single().supersedes)
            .isEqualTo("20261201000001")
        assertThat(disclosures.correctionsOf(listOf("20261201000001")))
            .containsExactly(disclosure, unlisted)
        assertThat(disclosures.ofStock("000660", 10)).isEmpty()
        assertThat(disclosures.known(listOf("20261201000002", "20261201000009")))
            .containsExactly("20261201000002")
        assertThat(
                write.queryForList(
                    "select document_id from kr_disclosure order by rcept_no",
                    String::class.java,
                )
            )
            .containsExactly("dart_20261201000002", null)
    }

    @Test
    @DisplayName("고유번호 대응을 바꾸면 목록에서 빠진 법인은 종목과의 대응만 지워지고, 기업개황이 채운 열은 남음")
    fun corpDirectoryReplace() {
        write.update("delete from dart_corp")
        val samsung = KrCorp("00126380", Symbol(Market.KR, "005930"), "삼성전자", "SAMSUNG ELECTRONICS")
        val gone = KrCorp("00000009", Symbol(Market.KR, "123450"), "빠질 법인", "Gone")
        assertThat(corps.lastSyncedAt()).isNull()

        corps.replace(listOf(samsung, gone), seenAt)
        write.update("update dart_corp set induty_code = '264' where corp_code = '00126380'")
        val later = seenAt.plusSeconds(3600)
        corps.replace(listOf(samsung.copy(name = "삼성전자(주)")), later)

        assertThat(corps.corpCodeOf(samsung.symbol)).isEqualTo("00126380")
        assertThat(corps.corpCodeOf(gone.symbol)).isNull()
        assertThat(corps.corpCodeOf(Symbol(Market.US, "NVDA"))).isNull()
        assertThat(corps.lastSyncedAt()).isEqualTo(later)
        assertThat(
                write.queryForMap(
                    "select corp_name, induty_code from dart_corp where corp_code = '00126380'"
                )
            )
            .containsEntry("corp_name", "삼성전자(주)")
            .containsEntry("induty_code", "264")
        assertThat(count("dart_corp")).isEqualTo(2)
    }

    @Test
    @DisplayName("미국 티커 대응을 바꾸면 목록에서 빠진 티커는 지워지고, 한 회사의 여러 티커가 같은 CIK를 가리킴")
    fun usDirectoryReplace() {
        write.update("delete from edgar_ticker")
        write.update("delete from edgar_entity")
        val apple = UsCompany("0000320193", Symbol(Market.US, "AAPL"), "Apple Inc.")
        val classA = UsCompany("0001652044", Symbol(Market.US, "GOOGL"), "Alphabet Inc.")
        val classC = classA.copy(symbol = Symbol(Market.US, "GOOG"))
        assertThat(usCompanies.lastSyncedAt()).isNull()

        usCompanies.replace(listOf(apple, classA, classC), seenAt)
        val later = seenAt.plusSeconds(3600)
        usCompanies.replace(listOf(classA, classC), later)

        assertThat(usCompanies.cikOf(apple.symbol)).isNull()
        assertThat(usCompanies.cikOf(classA.symbol)).isEqualTo("0001652044")
        assertThat(usCompanies.cikOf(classC.symbol)).isEqualTo("0001652044")
        assertThat(usCompanies.cikOf(Symbol(Market.KR, "005930"))).isNull()
        assertThat(usCompanies.lastSyncedAt()).isEqualTo(later)
        assertThat(count("edgar_entity")).isEqualTo(2)
    }

    private fun count(table: String): Int =
        write.queryForObject("select count(*) from $table", Int::class.java) ?: 0
}
