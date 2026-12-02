package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.NewsUnavailableException
import banghak.stock.core.domain.knowledge.Corpus
import banghak.stock.core.domain.knowledge.DocType
import banghak.stock.core.domain.knowledge.KnowledgeDocument
import banghak.stock.core.domain.knowledge.NewsArticle
import banghak.stock.core.domain.knowledge.NewsFeed
import banghak.stock.core.domain.knowledge.SymbolLink
import banghak.stock.core.domain.knowledge.SymbolLinkBasis
import banghak.stock.core.domain.market.ListingBoard
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.SecurityType
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.NewsPort
import banghak.stock.core.usecase.RegisterKnowledgeUseCase
import banghak.stock.support.MutableClock
import banghak.stock.support.fakes.FakeStockCatalog
import banghak.stock.support.fakes.MemoryStockMaster
import java.time.Duration
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class NewsCollectorTest {
    private val clock = MutableClock(Instant.parse("2026-12-01T14:00:00Z"))
    private val published = Instant.parse("2026-12-01T13:37:20Z")
    private val samsung = Symbol(Market.KR, "005930")
    private val master = MemoryStockMaster()
    private val registered = mutableListOf<KnowledgeDocument>()
    private val library =
        object : RegisterKnowledgeUseCase {
            override fun register(document: KnowledgeDocument) {
                registered += document
            }

            override fun purgeSource(source: String) = Unit
        }
    private val economy = NewsFeed("rss", "경제", "https://feed.example/economy.xml")
    private val stock = NewsFeed("rss", "증권", "https://feed.example/stock.xml")
    private val source = ScriptedNews(listOf(economy, stock))
    private val collector = NewsCollector(listOf(source), master, library, clock)

    @Test
    @DisplayName("기사는 공용 뉴스 문서로 등록되고, 처음 수집한 시각은 발행 시각이 아니라 받은 시각임")
    fun registersArticlesAsPublicNews() {
        master.saveAll(
            listOf(FakeStockCatalog.profileOf(samsung, ListingBoard.KOSPI)),
            clock.instant(),
        )
        val name = master.find(samsung)!!.name
        source.articles[economy] = listOf(article("https://news.example/1", "$name 실적 발표"))

        collector.collect()

        val document = registered.single()
        assertThat(document.corpus).isEqualTo(Corpus.Public)
        assertThat(document.docType).isEqualTo(DocType.NEWS)
        assertThat(document.source).isEqualTo("rss")
        assertThat(document.publishedAt).isEqualTo(published)
        assertThat(document.firstSeenAt).isEqualTo(clock.instant())
        assertThat(document.links).containsExactly(SymbolLink(samsung, SymbolLinkBasis.TITLE))
    }

    @Test
    @DisplayName("같은 링크의 기사는 다시 받아도 같은 식별자로 등록돼 저장소가 한 건으로 다룸")
    fun sameLinkKeepsSameId() {
        source.articles[economy] = listOf(article("https://news.example/1", "첫 수집"))
        collector.collect()
        clock.advance(Duration.ofMinutes(10))
        source.articles[economy] = listOf(article("https://news.example/1", "제목이 고쳐짐"))
        collector.collect()

        assertThat(registered.map { it.id }.distinct()).hasSize(1)
    }

    @Test
    @DisplayName("한 피드를 받지 못해도 나머지 피드는 계속 수집함")
    fun continuesPastFailedFeed() {
        source.failing += economy
        source.articles[stock] = listOf(article("https://news.example/2", "증권 소식"))

        collector.collect()

        assertThat(registered.map { it.title }).containsExactly("증권 소식")
    }

    @Test
    @DisplayName("우선주와 ETF 이름으로는 잇지 않고, 종목 마스터가 비어 있다가 채워지면 다음 수집부터 이음")
    fun linksOnlyCommonStocksAndPicksUpLateMaster() {
        source.articles[economy] = listOf(article("https://news.example/1", "005930 종목 소식"))
        collector.collect()
        assertThat(registered.single().links).isEmpty()

        val common = FakeStockCatalog.profileOf(samsung, ListingBoard.KOSPI)
        val preferred =
            common.copy(symbol = Symbol(Market.KR, "005935"), name = "우선주이름", isCommonShare = false)
        val etf =
            common.copy(
                symbol = Symbol(Market.KR, "069500"),
                name = "상장지수이름",
                securityType = SecurityType.ETF,
            )
        master.saveAll(listOf(common, preferred, etf), clock.instant())
        source.articles[economy] =
            listOf(article("https://news.example/2", "${common.name} 우선주이름 상장지수이름"))
        collector.collect()

        assertThat(registered.last().links.map { it.symbol }).containsExactly(samsung)
    }

    private fun article(url: String, title: String) = NewsArticle(title, "요약", url, published)

    private class ScriptedNews(override val feeds: List<NewsFeed>) : NewsPort {
        val articles = mutableMapOf<NewsFeed, List<NewsArticle>>()
        val failing = mutableSetOf<NewsFeed>()

        override fun fetch(feed: NewsFeed): List<NewsArticle> {
            if (feed in failing) throw NewsUnavailableException("${feed.name} 피드를 받지 못했습니다")
            return articles[feed].orEmpty()
        }
    }
}
