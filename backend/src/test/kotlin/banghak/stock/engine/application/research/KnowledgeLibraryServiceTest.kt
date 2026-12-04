package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.KnowledgeIndexFailureException
import banghak.stock.core.domain.knowledge.Corpus
import banghak.stock.core.domain.knowledge.DocumentId
import banghak.stock.core.domain.knowledge.IndexStatus
import banghak.stock.core.domain.knowledge.KnowledgeDocument
import banghak.stock.core.domain.knowledge.KnowledgeHit
import banghak.stock.core.domain.knowledge.KnowledgeQuery
import banghak.stock.core.port.KnowledgePort
import banghak.stock.engine.adapter.out.lucene.LuceneKnowledgeIndex
import banghak.stock.shared.config.StockholmProperties
import banghak.stock.support.MutableClock
import banghak.stock.support.fakes.KnowledgeFixtures.hynix
import banghak.stock.support.fakes.KnowledgeFixtures.jack
import banghak.stock.support.fakes.KnowledgeFixtures.news
import banghak.stock.support.fakes.KnowledgeFixtures.samsung
import banghak.stock.support.fakes.KnowledgeFixtures.seenAt
import banghak.stock.support.fakes.KnowledgeFixtures.walter
import banghak.stock.support.fakes.MemoryKnowledgeDocumentStore
import java.nio.file.Files
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class KnowledgeLibraryServiceTest {
    private val clock = MutableClock(seenAt)
    private val store = MemoryKnowledgeDocumentStore()
    private val index = RecordingIndex()
    private val service = KnowledgeLibraryService(store, index, clock)

    @Test
    @DisplayName("등록은 원문만 저장하고, 색인 실행이 대기 문서를 색인한 뒤 색인됨으로 표시함")
    fun registerThenIndex() {
        service.register(news("d1"))
        assertThat(index.indexed).isEmpty()

        service.indexPending()
        service.indexPending()

        assertThat(index.indexed.map { it.id.value }).containsExactly("d1")
        assertThat(store.pending(10)).isEmpty()
    }

    @Test
    @DisplayName("색인된 문서의 본문을 바꾸면 다음 색인 실행이 새 본문으로 다시 색인함")
    fun reindexesAfterTextReplaced() {
        service.register(news("d1"))
        service.indexPending()

        service.replaceText(DocumentId("d1"), "원문에서 읽은 새 본문")
        service.indexPending()

        assertThat(index.indexed.last().text).isEqualTo("원문에서 읽은 새 본문")
        assertThat(store.pending(10)).isEmpty()
    }

    @Test
    @DisplayName("대기 문서가 한 묶음(50건)을 넘으면 묶음을 이어 가며 모두 색인함")
    fun indexesInBatches() {
        (1..120).forEach { service.register(news("d${it.toString().padStart(3, '0')}")) }

        service.indexPending()

        assertThat(index.batches).containsExactly(50, 50, 20)
        assertThat(store.indexedCount()).isEqualTo(120)
    }

    @Test
    @DisplayName("색인이 실패하면 문서는 대기로 남아 다음 실행에서 다시 색인됨")
    fun failureLeavesDocumentsPending() {
        service.register(news("d1"))
        index.isFailing = true

        service.indexPending()
        assertThat(store.pending(10)).hasSize(1)

        index.isFailing = false
        service.indexPending()
        assertThat(store.pending(10)).isEmpty()
    }

    @Test
    @DisplayName("색인이 비어 있는데 색인했다고 적힌 문서가 있으면 전부 다시 색인함")
    fun rebuildsLostIndex() {
        service.register(news("d1"))
        service.indexPending()
        index.indexed.clear()

        service.indexPending()

        assertThat(index.indexed.map { it.id.value }).containsExactly("d1")
    }

    @Test
    @DisplayName("출처 단위 삭제는 색인과 원문에서 그 출처의 공용 문서를 지우고 개인 문서는 남김")
    fun purgeSourceRemovesPublicOnly() {
        service.register(news("naver1", source = "naver"))
        service.register(news("mine", source = "naver", corpus = Corpus.Personal(walter)))
        service.register(news("rss1"))

        service.purgeSource("naver")

        assertThat(index.removedSources).containsExactly("naver")
        assertThat(store.find(DocumentId("naver1"))).isNull()
        assertThat(store.find(DocumentId("mine"))).isNotNull()
        assertThat(store.find(DocumentId("rss1"))).isNotNull()
    }

    @Test
    @DisplayName("색인을 다시 만들어도 같은 질의의 검색 결과가 같음")
    fun reindexKeepsSearchResults() {
        val lucene =
            LuceneKnowledgeIndex(
                StockholmProperties(Files.createTempDirectory("stockholm-reindex-"))
            )
        val library = KnowledgeLibraryService(store, lucene, clock)
        listOf(
                news("d1"),
                news("d2", title = "반도체 수출이 늘었다", text = "지난달 수출 통계가 나왔다."),
                news("d3", title = "환율 동향", text = "원화가 강세를 보였다."),
            )
            .forEach(library::register)
        library.indexPending()
        val query = KnowledgeQuery("반도체 투자", walter, seenAt)
        val before = library.search(query)

        library.requestReindex()
        library.indexPending()

        assertThat(before.map { it.documentId.value }).containsExactly("d1", "d2")
        assertThat(library.search(query)).isEqualTo(before)
        lucene.close()
    }

    @Test
    @DisplayName("종목의 최근 자료는 지금까지 수집한 공용 자료만, 검색은 읽는 사람 본인의 개인 자료까지 돌려줌")
    fun browseUsesNowAndReaderScope() {
        val lucene =
            LuceneKnowledgeIndex(
                StockholmProperties(Files.createTempDirectory("stockholm-browse-"))
            )
        val library = KnowledgeLibraryService(store, lucene, clock)
        listOf(
                news("public"),
                news("later", firstSeenAt = seenAt.plusSeconds(60)),
                news("mine", corpus = Corpus.Personal(walter)),
                news("jacks", corpus = Corpus.Personal(jack)),
                news("hynix", symbol = hynix),
            )
            .forEach(library::register)
        library.indexPending()

        assertThat(library.recent(walter, samsung, emptySet(), 10).map { it.documentId.value })
            .containsExactly("public")
        assertThat(library.find(walter, "반도체", emptySet(), 10).map { it.documentId.value })
            .containsExactlyInAnyOrder("public", "mine", "hynix")
        clock.advance(java.time.Duration.ofMinutes(1))
        assertThat(library.recent(walter, samsung, emptySet(), 10).map { it.documentId.value })
            .containsExactly("later", "public")
        lucene.close()
    }

    private class RecordingIndex : KnowledgePort {
        val indexed = mutableListOf<KnowledgeDocument>()
        val batches = mutableListOf<Int>()
        val removedSources = mutableListOf<String>()
        var isFailing = false

        override fun search(query: KnowledgeQuery): List<KnowledgeHit> = emptyList()

        override fun index(documents: List<KnowledgeDocument>) {
            if (isFailing) throw KnowledgeIndexFailureException("지식 색인을 쓰지 못했습니다")
            indexed.removeAll { old -> documents.any { it.id == old.id } }
            indexed += documents
            batches += documents.size
        }

        override fun remove(ids: List<DocumentId>) {
            indexed.removeAll { it.id in ids }
        }

        override fun removeBySource(source: String) {
            removedSources += source
        }

        override fun status() = IndexStatus(indexed.size, 1)
    }
}
