package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.NewsUnavailableException
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.knowledge.Corpus
import banghak.stock.core.domain.knowledge.DocType
import banghak.stock.core.domain.knowledge.KnowledgeDocument
import banghak.stock.core.domain.knowledge.NewsArticle
import banghak.stock.core.domain.knowledge.SourceGrade
import banghak.stock.core.domain.knowledge.SymbolLink
import banghak.stock.core.domain.knowledge.SymbolLinkBasis
import banghak.stock.core.domain.knowledge.SymbolNews
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.NewsSearchPort
import banghak.stock.core.usecase.BrowseKnowledgeUseCase
import banghak.stock.core.usecase.BrowseSymbolNewsUseCase
import banghak.stock.core.usecase.LookupStockUseCase
import banghak.stock.core.usecase.MaintainKnowledgeIndexUseCase
import banghak.stock.core.usecase.RegisterKnowledgeUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 종목 서랍의 뉴스 목록을 만듦.
 * 공용 피드는 시황 기사가 많아 종목에 이어지는 기사가 적으므로, 서랍을 연 종목은 이름으로 한 번 더 찾아 공용 문서로 등록함.
 * 어떤 사용자가 어떤 종목을 봤는지는 남기지 않음(종목별 마지막 조회 시각만 기억함).
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class SymbolNewsService(
    private val search: NewsSearchPort,
    private val stocks: LookupStockUseCase,
    private val library: RegisterKnowledgeUseCase,
    private val index: MaintainKnowledgeIndexUseCase,
    private val knowledge: BrowseKnowledgeUseCase,
    private val clock: Clock,
) : BrowseSymbolNewsUseCase {
    private val nextFetchAt = ConcurrentHashMap<Symbol, Instant>()

    override fun news(reader: UserId, symbol: Symbol, limit: Int): SymbolNews {
        val isDelayed = !refreshIfDue(symbol)
        val hits =
            knowledge
                .recent(reader, symbol, setOf(DocType.NEWS), MAX_HITS)
                .sortedByDescending { it.publishedAt }
                .take(limit.coerceIn(1, MAX_HITS))
        return SymbolNews(hits, isDelayed)
    }

    // 받지 못했으면 false.
    // 아직 다시 받을 때가 아니면 받은 것으로 침
    private fun refreshIfDue(symbol: Symbol): Boolean {
        val now = clock.instant()
        if (nextFetchAt[symbol]?.isAfter(now) == true) return true
        val name = stocks.find(symbol)?.name ?: return true
        return try {
            val newest = search.search(name).sortedByDescending { it.publishedAt }.take(MAX_NEW)
            newest.forEach { library.register(documentOf(it, symbol, now)) }
            // 등록한 기사가 이번 응답에 바로 보이도록 색인 주기를 기다리지 않음
            index.indexPending()
            nextFetchAt[symbol] = now.plus(FETCH_INTERVAL)
            true
        } catch (e: NewsUnavailableException) {
            log.warn("{} 뉴스를 새로 받지 못했다: {}", symbol, e.message)
            nextFetchAt[symbol] = now.plus(RETRY_AFTER_FAILURE)
            false
        }
    }

    private fun documentOf(article: NewsArticle, symbol: Symbol, seenAt: Instant) =
        KnowledgeDocument(
            id = article.documentId(),
            corpus = Corpus.Public,
            docType = DocType.NEWS,
            grade = SourceGrade.N,
            source = search.source,
            title = article.title,
            text = article.summary,
            publishedAt = article.publishedAt,
            firstSeenAt = seenAt,
            url = article.url,
            // 그 종목 이름으로 찾은 기사이므로 제목에 이름이 있다고 보고 이음
            links = listOf(SymbolLink(symbol, SymbolLinkBasis.TITLE)),
        )

    companion object {
        // 검색 한 번에 100건 안팎이 오지만 서랍에 보일 만큼만 등록함
        private const val MAX_NEW = 30
        private const val MAX_HITS = 50
        private val FETCH_INTERVAL: Duration = Duration.ofMinutes(10)
        private val RETRY_AFTER_FAILURE: Duration = Duration.ofMinutes(1)
        private val log = LoggerFactory.getLogger(SymbolNewsService::class.java)
    }
}
