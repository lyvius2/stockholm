package banghak.stock.engine.adapter.out.lucene

import banghak.stock.core.domain.knowledge.Corpus
import banghak.stock.core.domain.knowledge.DocType
import banghak.stock.core.domain.knowledge.DocumentId
import banghak.stock.core.domain.knowledge.KnowledgeQuery
import banghak.stock.core.domain.knowledge.KnowledgeScope
import banghak.stock.shared.config.StockholmProperties
import banghak.stock.support.fakes.KnowledgeFixtures.hynix
import banghak.stock.support.fakes.KnowledgeFixtures.jack
import banghak.stock.support.fakes.KnowledgeFixtures.news
import banghak.stock.support.fakes.KnowledgeFixtures.samsung
import banghak.stock.support.fakes.KnowledgeFixtures.seenAt
import banghak.stock.support.fakes.KnowledgeFixtures.walter
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** 실제 Lucene 색인을 임시 폴더에 만들어 검색 규칙을 검증함. */
class LuceneKnowledgeIndexTest {
    private val folder: Path = Files.createTempDirectory("stockholm-lucene-")
    private var index = LuceneKnowledgeIndex(StockholmProperties(folder))

    @AfterEach fun close() = index.close()

    @Test
    @DisplayName("기준 시점보다 1밀리초라도 뒤에 수집한 문서는 나오지 않고, 정확히 그 시각에 수집한 문서는 나옴")
    fun neverReturnsFutureDocuments() {
        index.index(listOf(news("d1")))

        assertThat(ids(query(asOf = seenAt.minusMillis(1)))).isEmpty()
        assertThat(ids(query(asOf = seenAt))).containsExactly("d1")
        assertThat(ids(query(text = "", asOf = seenAt.minusMillis(1)))).isEmpty()
    }

    @Test
    @DisplayName("시작 시각을 주면 그 시각부터 기준 시점까지 수집한 문서만 나옴")
    fun fromBoundsTheWindow() {
        index.index(
            listOf(news("old", firstSeenAt = seenAt.minus(Duration.ofDays(3))), news("new"))
        )

        assertThat(ids(query().copy(from = seenAt.minus(Duration.ofDays(1)))))
            .containsExactly("new")
        assertThat(ids(query().copy(from = seenAt.minus(Duration.ofDays(3)))))
            .containsExactlyInAnyOrder("old", "new")
    }

    @Test
    @DisplayName("개인 문서는 주인만 찾을 수 있고, 공용 범위만 물으면 본인의 개인 문서도 나오지 않음")
    fun personalDocumentsStayWithOwner() {
        index.index(
            listOf(
                news("public"),
                news("walters", corpus = Corpus.Personal(walter)),
                news("jacks", corpus = Corpus.Personal(jack)),
                news("family", corpus = Corpus.Family),
            )
        )
        val everything = KnowledgeScope.entries.toSet()

        assertThat(ids(query(scopes = everything)))
            .containsExactlyInAnyOrder("public", "walters", "family")
        assertThat(ids(query(scopes = everything).copy(reader = jack)))
            .containsExactlyInAnyOrder("public", "jacks", "family")
        assertThat(ids(query(scopes = setOf(KnowledgeScope.USER)))).containsExactly("walters")
        assertThat(ids(query())).containsExactly("public")
    }

    @Test
    @DisplayName("조사가 붙은 낱말도 형태소로 찾고, 제목에 맞은 문서가 본문에만 맞은 문서보다 앞에 옴")
    fun koreanMorphemesAndTitleBoost() {
        index.index(
            listOf(
                news("body", title = "평택 공장 소식", text = "삼성전자가 반도체를 증산한다."),
                news("title", title = "반도체 수출이 늘었다", text = "지난달 수출 통계가 나왔다."),
                news("other", title = "환율 동향", text = "원화가 강세를 보였다."),
            )
        )

        assertThat(ids(query(text = "반도체는"))).containsExactly("title", "body")
        assertThat(ids(query(text = "!!! ???"))).isEmpty()
    }

    @Test
    @DisplayName("종목과 문서 유형으로 좁히고, 질의가 비어 있으면 최근 수집순으로 돌려줌")
    fun filtersAndRecencyListing() {
        index.index(
            listOf(
                news("s1", firstSeenAt = seenAt.minus(Duration.ofHours(2))),
                news("s2", firstSeenAt = seenAt.minus(Duration.ofHours(1))),
                news("h1", symbol = hynix),
            )
        )

        assertThat(ids(query(text = "").copy(symbols = setOf(samsung)))).containsExactly("s2", "s1")
        assertThat(ids(query(text = "").copy(symbols = setOf(hynix)))).containsExactly("h1")
        assertThat(ids(query().copy(docTypes = setOf(DocType.KR_DISCLOSURE)))).isEmpty()
        assertThat(ids(query(text = "").copy(topK = 2))).containsExactly("h1", "s2")
    }

    @Test
    @DisplayName("정정본을 수집하기 전의 기준 시점에는 원본이, 수집한 뒤에는 정정본만 나옴")
    fun supersededVersionsFollowAsOf() {
        val corrected = seenAt.plus(Duration.ofHours(1))
        index.index(listOf(news("v1"), news("v2", firstSeenAt = corrected, supersedes = "v1")))

        assertThat(ids(query(asOf = corrected.minusMillis(1)))).containsExactly("v1")
        assertThat(ids(query(asOf = corrected))).containsExactly("v2")
    }

    @Test
    @DisplayName("긴 문서는 여러 조각으로 색인되지만 결과에는 한 번만 나오고, 맞은 조각을 발췌로 실음")
    fun longDocumentAppearsOnce() {
        val filler = (1..200).joinToString(" ") { "원화가 강세를 보였다." }
        index.index(listOf(news("long", text = "$filler\n\n삼성전자가 배당을 늘린다.\n\n$filler")))

        val hits = index.search(query(text = "배당"))

        assertThat(index.status().chunkCount).isGreaterThan(1)
        assertThat(hits).hasSize(1)
        assertThat(hits.single().excerpt).contains("배당")
        assertThat(hits.single().url).isEqualTo("https://news.example/long")
    }

    @Test
    @DisplayName("조각이 많은 최신 문서가 후보를 차지해도 요청한 건수만큼 다른 문서를 채움")
    fun longDocumentDoesNotCrowdOutOthers() {
        val later = seenAt.plus(Duration.ofHours(1))
        val manyChunks = (1..300).joinToString("\n\n") { "원화가 강세를 보였다. ".repeat(60) }
        index.index(listOf(news("old"), news("long", firstSeenAt = later, text = manyChunks)))

        assertThat(index.status().chunkCount).isGreaterThan(11)
        assertThat(ids(query(text = "", asOf = later).copy(topK = 2)))
            .containsExactly("long", "old")
    }

    @Test
    @DisplayName("낡은 판본이 후보를 차지해도 가장 새 판본을 찾아 돌려줌")
    fun supersededVersionsDoNotCrowdOutCurrent() {
        val versions = (2..8).map { news("v$it", supersedes = "v${it - 1}") }
        index.index(listOf(news("v1")) + versions)

        assertThat(ids(query().copy(topK = 1))).containsExactly("v8")
    }

    @Test
    @DisplayName("같은 문서를 다시 색인하면 바뀌고, 문서 단위·출처 단위로 뺄 수 있으며 출처 단위는 공용 문서만 뺌")
    fun reindexAndRemoval() {
        index.index(listOf(news("d1"), news("d2"), news("mine", corpus = Corpus.Personal(walter))))
        index.index(listOf(news("d1", title = "환율 동향", text = "원화가 강세를 보였다.")))

        assertThat(ids(query(scopes = KnowledgeScope.entries.toSet())))
            .containsExactlyInAnyOrder("d2", "mine")
        assertThat(index.status().chunkCount).isEqualTo(3)

        index.remove(listOf(DocumentId("d2")))
        index.removeBySource("rss")

        assertThat(ids(query(text = "", scopes = KnowledgeScope.entries.toSet())))
            .containsExactly("mine")
    }

    @Test
    @DisplayName("색인은 다시 열어도 남아 있음")
    fun survivesReopen() {
        index.index(listOf(news("d1")))
        index.close()

        index = LuceneKnowledgeIndex(StockholmProperties(folder))

        assertThat(ids(query())).containsExactly("d1")
    }

    private fun query(
        text: String = "반도체 투자",
        asOf: java.time.Instant = seenAt,
        scopes: Set<KnowledgeScope> = setOf(KnowledgeScope.PUBLIC),
    ) = KnowledgeQuery(text, walter, asOf, scopes)

    private fun ids(query: KnowledgeQuery): List<String> =
        index.search(query).map { it.documentId.value }
}
