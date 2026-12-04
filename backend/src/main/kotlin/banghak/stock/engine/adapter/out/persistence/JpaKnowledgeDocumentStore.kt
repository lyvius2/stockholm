package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.knowledge.Corpus
import banghak.stock.core.domain.knowledge.DocType
import banghak.stock.core.domain.knowledge.DocumentId
import banghak.stock.core.domain.knowledge.KnowledgeDocument
import banghak.stock.core.domain.knowledge.KnowledgeScope
import banghak.stock.core.domain.knowledge.SourceGrade
import banghak.stock.core.domain.knowledge.SymbolLink
import banghak.stock.core.domain.knowledge.SymbolLinkBasis
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.KnowledgeDocumentStorePort
import banghak.stock.engine.adapter.out.persistence.entity.IndexStatusEntity
import banghak.stock.engine.adapter.out.persistence.entity.KnowledgeDocumentEntity
import banghak.stock.engine.adapter.out.persistence.entity.KnowledgeSymbolEntity
import banghak.stock.engine.adapter.out.persistence.entity.KnowledgeSymbolKey
import banghak.stock.engine.adapter.out.persistence.repository.IndexStatusRepository
import banghak.stock.engine.adapter.out.persistence.repository.KnowledgeDocumentRepository
import banghak.stock.engine.adapter.out.persistence.repository.KnowledgeSymbolRepository
import banghak.stock.shared.config.RuntimeProfiles
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import java.util.HexFormat
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

@Component
@Profile(RuntimeProfiles.ENGINE)
class JpaKnowledgeDocumentStore(
    private val documents: KnowledgeDocumentRepository,
    private val symbols: KnowledgeSymbolRepository,
    private val statuses: IndexStatusRepository,
    private val clock: Clock,
) : KnowledgeDocumentStorePort {
    @Transactional
    override fun save(document: KnowledgeDocument) {
        if (documents.existsById(document.id.value)) return
        documents.save(toEntity(document))
        symbols.saveAll(document.links.map { toEntity(document.id, it) })
        statuses.save(IndexStatusEntity(document.id.value, null))
    }

    @Transactional(readOnly = true)
    override fun find(id: DocumentId): KnowledgeDocument? =
        documents.findById(id.value).orElse(null)?.let { toDomain(listOf(it)).single() }

    @Transactional
    override fun replaceText(id: DocumentId, text: String) {
        val document = documents.findById(id.value).orElse(null) ?: return
        val replaced = documents.replaceText(id.value, text, hashOf(document.title, text))
        if (replaced > 0) statuses.requeue(id.value)
    }

    @Transactional(readOnly = true)
    override fun pending(limit: Int): List<KnowledgeDocument> {
        val ids = statuses.findPending(Limit.of(limit))
        return toDomain(documents.findAllById(ids).sortedBy { it.documentId })
    }

    @Transactional
    override fun markIndexed(ids: List<DocumentId>, at: Instant) {
        if (ids.isNotEmpty()) statuses.markIndexed(ids.map { it.value }, at)
    }

    @Transactional(readOnly = true) override fun indexedCount(): Long = statuses.countIndexed()

    @Transactional
    override fun resetIndexed() {
        statuses.resetIndexed()
    }

    @Transactional
    override fun deleteBySource(source: String) {
        documents.deleteShared(source)
    }

    private fun toDomain(rows: List<KnowledgeDocumentEntity>): List<KnowledgeDocument> {
        if (rows.isEmpty()) return emptyList()
        val links = symbols.findLinks(rows.map { it.documentId }).groupBy { it.key.documentId }
        return rows.map { row ->
            KnowledgeDocument(
                id = DocumentId(row.documentId),
                corpus = corpusOf(row),
                docType = DocType.valueOf(row.docType),
                grade = SourceGrade.valueOf(row.grade),
                source = row.source,
                title = row.title,
                text = row.rawText.orEmpty(),
                publishedAt = row.publishedAt,
                firstSeenAt = row.firstSeenAt,
                url = row.url,
                links = links[row.documentId].orEmpty().map(::toDomain),
                isBackfilled = row.backfilled,
                supersedes = row.supersedesId?.let(::DocumentId),
            )
        }
    }

    private fun corpusOf(row: KnowledgeDocumentEntity): Corpus =
        when (KnowledgeScope.valueOf(row.scope)) {
            KnowledgeScope.PUBLIC -> Corpus.Public
            KnowledgeScope.FAMILY -> Corpus.Family
            KnowledgeScope.USER -> Corpus.Personal(UserId(checkNotNull(row.userId)))
        }

    private fun toDomain(row: KnowledgeSymbolEntity) =
        SymbolLink(
            Symbol(Market.valueOf(row.key.market), row.key.code),
            SymbolLinkBasis.valueOf(row.basis),
        )

    private fun toEntity(document: KnowledgeDocument) =
        KnowledgeDocumentEntity(
            documentId = document.id.value,
            scope = document.corpus.scope.name,
            userId = (document.corpus as? Corpus.Personal)?.owner?.value,
            docType = document.docType.name,
            grade = document.grade.name,
            source = document.source,
            url = document.url,
            title = document.title,
            publishedAt = document.publishedAt,
            firstSeenAt = document.firstSeenAt,
            backfilled = document.isBackfilled,
            contentHash = hashOf(document.title, document.text),
            supersedesId = document.supersedes?.value,
            rawText = document.text,
            createdAt = clock.instant(),
        )

    private fun toEntity(id: DocumentId, link: SymbolLink) =
        KnowledgeSymbolEntity(
            KnowledgeSymbolKey(id.value, link.symbol.market.name, link.symbol.code),
            link.basis.name,
        )

    private fun hashOf(title: String, text: String): String =
        HexFormat.of()
            .formatHex(MessageDigest.getInstance("SHA-256").digest("$title\n$text".toByteArray()))
}
