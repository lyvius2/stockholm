package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.NewsUnavailableException
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.knowledge.Corpus
import banghak.stock.core.domain.knowledge.DocType
import banghak.stock.core.domain.knowledge.DocumentId
import banghak.stock.core.domain.knowledge.KnowledgeDocument
import banghak.stock.core.domain.knowledge.KnowledgeHit
import banghak.stock.core.domain.knowledge.NewsArticle
import banghak.stock.core.domain.knowledge.SourceGrade
import banghak.stock.core.domain.knowledge.SymbolNews
import banghak.stock.core.domain.market.ListingBoard
import banghak.stock.core.domain.market.SecurityType
import banghak.stock.core.domain.market.StockQuery
import banghak.stock.core.domain.market.StockSummary
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.port.NewsSearchPort
import banghak.stock.core.usecase.BrowseKnowledgeUseCase
import banghak.stock.core.usecase.LookupStockUseCase
import banghak.stock.core.usecase.MaintainKnowledgeIndexUseCase
import banghak.stock.core.usecase.RegisterKnowledgeUseCase
import banghak.stock.support.MutableClock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class SymbolNewsServiceTest {
    private val clock = MutableClock(Instant.parse("2026-12-02T01:00:00Z"))
    private val samsung = TradingFixtures.samsung
    private val reader = TradingFixtures.user
    private val keywords = mutableListOf<String>()
    private var found: () -> List<NewsArticle> = { emptyList() }
    private val registered = mutableListOf<KnowledgeDocument>()
    private var indexRuns = 0
    private val search =
        object : NewsSearchPort {
            override val source = "google-news"

            override fun search(keyword: String): List<NewsArticle> {
                keywords += keyword
                return found()
            }
        }
    private val stocks =
        object : LookupStockUseCase {
            override fun find(symbol: Symbol) =
                StockSummary(
                        samsung,
                        "삼성전자",
                        "Samsung",
                        ListingBoard.KOSPI,
                        SecurityType.STOCK,
                        false,
                    )
                    .takeIf { symbol == samsung }

            override fun search(query: StockQuery): List<StockSummary> = emptyList()
        }
    private val library =
        object : RegisterKnowledgeUseCase {
            override fun register(document: KnowledgeDocument) {
                registered += document
            }

            override fun purgeSource(source: String) = Unit
        }
    private val index =
        object : MaintainKnowledgeIndexUseCase {
            override fun indexPending() {
                indexRuns++
            }

            override fun requestReindex() = Unit
        }
    // 등록된 문서를 수집순으로 돌려주는 조회
    private val knowledge =
        object : BrowseKnowledgeUseCase {
            override fun recent(
                reader: UserId,
                symbol: Symbol,
                docTypes: Set<DocType>,
                limit: Int,
            ): List<KnowledgeHit> =
                registered.filter { symbol in it.symbols }.map(::hitOf).take(limit)

            override fun find(
                reader: UserId,
                text: String,
                docTypes: Set<DocType>,
                limit: Int,
            ): List<KnowledgeHit> = emptyList()
        }
    private val service = SymbolNewsService(search, stocks, library, index, knowledge, clock)

    @Test
    @DisplayName("종목 이름으로 찾은 기사를 그 종목의 공용 뉴스로 등록해 바로 색인하고, 발행 시각이 늦은 순으로 돌려줌")
    fun fetchesRegistersAndSortsByPublishedTime() {
        found = {
            listOf(article("old", "2026-12-01T00:00:00Z"), article("new", "2026-12-02T00:30:00Z"))
        }

        val news = service.news(reader, samsung, 10)

        assertThat(keywords).containsExactly("삼성전자")
        assertThat(registered).allMatch {
            it.corpus == Corpus.Public && it.source == "google-news" && samsung in it.symbols
        }
        assertThat(registered).allMatch { it.firstSeenAt == clock.instant() }
        assertThat(indexRuns).isEqualTo(1)
        assertThat(news.hits.map { it.title }).containsExactly("new", "old")
        assertThat(news.isDelayed).isFalse()
    }

    @Test
    @DisplayName("한 번 받은 종목은 10분 동안 다시 찾지 않고, 정확히 10분이 되면 다시 찾음")
    fun refetchesAfterTenMinutes() {
        service.news(reader, samsung, 10)
        clock.advance(Duration.ofMinutes(10).minusMillis(1))
        service.news(reader, samsung, 10)
        assertThat(keywords).hasSize(1)

        clock.advance(Duration.ofMillis(1))
        service.news(reader, samsung, 10)
        assertThat(keywords).hasSize(2)
    }

    @Test
    @DisplayName("새 기사를 받지 못하면 모아 둔 기사로 답하며 지연으로 표시하고, 1분 뒤에 다시 시도함")
    fun fallsBackToStoredNewsWhenSearchFails() {
        found = { listOf(article("stored", "2026-12-01T00:00:00Z")) }
        service.news(reader, samsung, 10)
        clock.advance(Duration.ofMinutes(10))
        found = { throw NewsUnavailableException("검색 실패") }

        val news = service.news(reader, samsung, 10)

        assertThat(news.hits.map { it.title }).containsExactly("stored")
        assertThat(news.isDelayed).isTrue()

        clock.advance(Duration.ofSeconds(59))
        val stillDelayed = service.news(reader, samsung, 10)
        assertThat(keywords).hasSize(2)
        assertThat(stillDelayed.isDelayed).isTrue()
        clock.advance(Duration.ofSeconds(1))
        service.news(reader, samsung, 10)
        assertThat(keywords).hasSize(3)
    }

    @Test
    @DisplayName("같은 종목을 동시에 물어도 검색은 한 번만 하고, 기다린 요청도 같은 기사를 받음")
    fun concurrentRequestsShareOneSearch() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        found = {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            listOf(article("shared", "2026-12-02T00:30:00Z"))
        }

        Executors.newVirtualThreadPerTaskExecutor().use { executor ->
            val first = executor.submit<SymbolNews> { service.news(reader, samsung, 10) }
            entered.await(5, TimeUnit.SECONDS)
            val second = executor.submit<SymbolNews> { service.news(reader, samsung, 10) }
            release.countDown()

            assertThat(first.get(5, TimeUnit.SECONDS).isDelayed).isFalse()
            assertThat(second.get(5, TimeUnit.SECONDS).hits.map { it.title })
                .containsExactly("shared")
        }
        assertThat(keywords).hasSize(1)
        assertThat(registered).hasSize(1)
    }

    @Test
    @DisplayName("검색 결과가 많아도 가장 새 기사 30건만 등록하고, 종목 마스터에 없는 종목은 찾지 않음")
    fun limitsRegisteredArticlesAndSkipsUnknownStocks() {
        found = {
            (1..40).map {
                article(
                    "a$it",
                    Instant.parse("2026-12-01T00:00:00Z").plusSeconds(it * 60L).toString(),
                )
            }
        }

        service.news(reader, samsung, 50)
        assertThat(registered).hasSize(30)
        assertThat(registered.map { it.title }).contains("a40").doesNotContain("a10")

        service.news(reader, Symbol(samsung.market, "000660"), 10)
        assertThat(keywords).hasSize(1)
    }

    private fun article(title: String, publishedAt: String) =
        NewsArticle(title, "", "https://news.example/$title", Instant.parse(publishedAt))

    private fun hitOf(document: KnowledgeDocument) =
        KnowledgeHit(
            DocumentId(document.id.value),
            document.docType,
            SourceGrade.N,
            document.source,
            document.title,
            "",
            document.url,
            document.publishedAt,
            document.firstSeenAt,
            0.0,
        )
}
