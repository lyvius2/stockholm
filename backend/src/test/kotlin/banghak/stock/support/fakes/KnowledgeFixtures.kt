package banghak.stock.support.fakes

import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.knowledge.BodyStatus
import banghak.stock.core.domain.knowledge.Corpus
import banghak.stock.core.domain.knowledge.DisclosureBodyRule
import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.DocType
import banghak.stock.core.domain.knowledge.DocumentId
import banghak.stock.core.domain.knowledge.KnowledgeDocument
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.knowledge.SourceGrade
import banghak.stock.core.domain.knowledge.SymbolLink
import banghak.stock.core.domain.knowledge.SymbolLinkBasis
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.BodyBacklogQuery
import banghak.stock.core.port.DisclosureStorePort
import banghak.stock.core.port.KnowledgeDocumentStorePort
import java.time.Instant
import java.time.LocalDate

object KnowledgeFixtures {
    val walter = UserId("u_01M8K8XTY7SZJCY8SN0F7HB4DN")
    val jack = UserId("u_01M8K8XTY7SZJCY8SN0F7HB4DP")
    val samsung = Symbol(Market.KR, "005930")
    val hynix = Symbol(Market.KR, "000660")
    val seenAt: Instant = Instant.parse("2026-12-01T00:00:00Z")

    /** 삼성전자 뉴스 한 건을 기본으로, 테스트가 다르게 하려는 값만 바꿔 만듦. */
    fun news(
        id: String,
        title: String = "삼성전자, 반도체 투자를 확대",
        text: String = "삼성전자가 평택 공장의 반도체 생산 설비 투자를 늘리기로 했다.",
        firstSeenAt: Instant = seenAt,
        corpus: Corpus = Corpus.Public,
        symbol: Symbol = samsung,
        source: String = "rss",
        supersedes: String? = null,
    ) =
        KnowledgeDocument(
            id = DocumentId(id),
            corpus = corpus,
            docType = DocType.NEWS,
            grade = SourceGrade.N,
            source = source,
            title = title,
            text = text,
            publishedAt = firstSeenAt,
            firstSeenAt = firstSeenAt,
            url = "https://news.example/$id",
            links = listOf(SymbolLink(symbol, SymbolLinkBasis.TITLE)),
            supersedes = supersedes?.let(::DocumentId),
        )
}

/**
 * 원문 저장소의 메모리 구현.
 * 저장한 순서를 식별자 순서로 삼음.
 */
class MemoryKnowledgeDocumentStore : KnowledgeDocumentStorePort {
    private val documents = linkedMapOf<DocumentId, KnowledgeDocument>()
    private val indexedAt = mutableMapOf<DocumentId, Instant>()

    override fun save(document: KnowledgeDocument) {
        documents.putIfAbsent(document.id, document)
    }

    override fun find(id: DocumentId): KnowledgeDocument? = documents[id]

    override fun replaceText(id: DocumentId, text: String) {
        val old = documents[id]?.takeIf { it.corpus == Corpus.Public } ?: return
        documents[id] = old.copy(text = text)
        indexedAt.remove(id)
    }

    override fun pending(limit: Int): List<KnowledgeDocument> =
        documents.values.filter { it.id !in indexedAt }.sortedBy { it.id.value }.take(limit)

    override fun markIndexed(ids: List<DocumentId>, at: Instant) {
        ids.forEach { indexedAt[it] = at }
    }

    override fun indexedCount(): Long = indexedAt.size.toLong()

    override fun resetIndexed() = indexedAt.clear()

    override fun deleteBySource(source: String) {
        val removed =
            documents.values.filter {
                it.source == source &&
                    it.corpus == banghak.stock.core.domain.knowledge.Corpus.Public
            }
        removed.forEach {
            documents.remove(it.id)
            indexedAt.remove(it.id)
        }
    }
}

/** 접수번호 순으로 기억하는 공시 저장소. */
class MemoryDisclosureStore : DisclosureStorePort {
    val saved = sortedMapOf<String, KrDisclosure>()

    override fun known(receiptNos: Collection<String>): Set<String> =
        receiptNos.filter { it in saved }.toSet()

    override fun save(disclosure: KrDisclosure) {
        saved.putIfAbsent(disclosure.entry.receiptNo, disclosure)
    }

    override fun latestReceivedOn(): LocalDate? = saved.values.maxOfOrNull { it.entry.receivedOn }

    override fun ofCorp(corpCode: String): List<KrDisclosure> =
        saved.values.filter { it.entry.corpCode == corpCode }

    override fun ofStock(stockCode: String, limit: Int): List<KrDisclosure> =
        saved.values.filter { it.entry.symbol?.code == stockCode }.reversed().take(limit)

    override fun correctionsOf(receiptNos: Collection<String>): List<KrDisclosure> =
        saved.values.filter { it.supersedes in receiptNos }

    override fun unclassified(): List<KrDisclosure> =
        saved.values.filter { it.category == DisclosureCategory.UNCLASSIFIED }

    override fun recategorize(receiptNos: Collection<String>, category: DisclosureCategory) {
        receiptNos.forEach {
            saved.computeIfPresent(it) { _, old -> old.copy(category = category) }
        }
    }

    /**
     * 원문을 받아 본 기록.
     * 접수번호마다 시도한 순서대로 쌓임.
     */
    val bodyRecords = mutableMapOf<String, MutableList<Pair<BodyStatus, Instant>>>()

    override fun awaitingBody(query: BodyBacklogQuery): List<KrDisclosure> =
        saved.values
            .filter { it.entry.symbol != null && it.category in query.categories }
            .filter { isAwaiting(bodyRecords[it.entry.receiptNo].orEmpty(), query.retryBefore) }
            .reversed()
            .take(query.limit)

    override fun recordBody(receiptNo: String, status: BodyStatus, at: Instant) {
        bodyRecords.getOrPut(receiptNo) { mutableListOf() } += status to at
    }

    private fun isAwaiting(records: List<Pair<BodyStatus, Instant>>, retryBefore: Instant) =
        records.isEmpty() ||
            (records.last().first == BodyStatus.FAILED &&
                records.size < DisclosureBodyRule.MAX_ATTEMPTS &&
                records.last().second < retryBefore)
}
