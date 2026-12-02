package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.NewsUnavailableException
import banghak.stock.core.domain.knowledge.Corpus
import banghak.stock.core.domain.knowledge.DocType
import banghak.stock.core.domain.knowledge.KnowledgeDocument
import banghak.stock.core.domain.knowledge.NewsArticle
import banghak.stock.core.domain.knowledge.NewsFeed
import banghak.stock.core.domain.knowledge.SourceGrade
import banghak.stock.core.domain.knowledge.SymbolLinker
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.SecurityType
import banghak.stock.core.port.NewsPort
import banghak.stock.core.port.StockMasterPort
import banghak.stock.core.usecase.CollectNewsUseCase
import banghak.stock.core.usecase.RegisterKnowledgeUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.Duration
import java.time.Instant
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 뉴스 피드를 돌며 기사를 지식 저장소에 공용 문서로 등록함.
 * 같은 링크의 기사는 식별자가 같아 다시 받아도 처음 수집한 시각이 바뀌지 않음.
 * 종목 연결은 국내 보통주 이름으로만 함(우선주·ETF 이름은 기사에 그대로 나오는 일이 드물고 잘못 잇기 쉬움).
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class NewsCollector(
    private val sources: List<NewsPort>,
    private val stocks: StockMasterPort,
    private val library: RegisterKnowledgeUseCase,
    private val clock: Clock,
) : CollectNewsUseCase {
    @Volatile private var cachedLinker: CachedLinker? = null

    override fun collect() {
        val feeds = sources.flatMap { source -> source.feeds.map { source to it } }
        if (feeds.isEmpty()) return
        val linker = linker()
        feeds.forEach { (source, feed) -> collectFeed(source, feed, linker) }
    }

    private fun collectFeed(source: NewsPort, feed: NewsFeed, linker: SymbolLinker) {
        val articles =
            try {
                source.fetch(feed)
            } catch (e: NewsUnavailableException) {
                log.warn("뉴스 피드 {}를 받지 못했다: {}", feed.name, e.message)
                return
            }
        val seenAt = clock.instant()
        articles.forEach { library.register(documentOf(feed, it, linker, seenAt)) }
    }

    private fun documentOf(
        feed: NewsFeed,
        article: NewsArticle,
        linker: SymbolLinker,
        seenAt: Instant,
    ) =
        KnowledgeDocument(
            id = article.documentId(),
            corpus = Corpus.Public,
            docType = DocType.NEWS,
            grade = SourceGrade.N,
            source = feed.source,
            title = article.title,
            text = article.summary,
            publishedAt = article.publishedAt,
            firstSeenAt = seenAt,
            url = article.url,
            links = linker.link(article.title, article.summary),
        )

    // 종목 마스터가 아직 비어 있으면(첫 동기화 전) 캐시하지 않아, 동기화가 끝난 뒤 곧 이름을 얻게 함
    private fun linker(): SymbolLinker {
        val cached = cachedLinker
        val now = clock.instant()
        if (cached != null && Duration.between(cached.builtAt, now) < LINKER_TTL)
            return cached.linker
        val names =
            stocks
                .listed(Market.KR)
                .filter { it.securityType == SecurityType.STOCK && !it.isPreferred }
                .associate { it.name to it.symbol }
        val linker = SymbolLinker(names)
        if (names.isNotEmpty()) cachedLinker = CachedLinker(linker, now)
        return linker
    }

    private class CachedLinker(val linker: SymbolLinker, val builtAt: Instant)

    companion object {
        // 종목 마스터는 하루 한 번 바뀌므로 이름 사전은 한 시간마다 다시 만들면 충분함
        private val LINKER_TTL: Duration = Duration.ofHours(1)
        private val log = LoggerFactory.getLogger(NewsCollector::class.java)
    }
}
