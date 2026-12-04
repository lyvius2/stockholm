package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.KnowledgeIndexFailureException
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.knowledge.DocType
import banghak.stock.core.domain.knowledge.DocumentId
import banghak.stock.core.domain.knowledge.KnowledgeDocument
import banghak.stock.core.domain.knowledge.KnowledgeHit
import banghak.stock.core.domain.knowledge.KnowledgeQuery
import banghak.stock.core.domain.knowledge.KnowledgeScope
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.KnowledgeDocumentStorePort
import banghak.stock.core.port.KnowledgePort
import banghak.stock.core.usecase.BrowseKnowledgeUseCase
import banghak.stock.core.usecase.MaintainKnowledgeIndexUseCase
import banghak.stock.core.usecase.RegisterKnowledgeUseCase
import banghak.stock.core.usecase.ReviseKnowledgeUseCase
import banghak.stock.core.usecase.SearchKnowledgeUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.util.concurrent.locks.ReentrantLock
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 지식 문서의 등록·색인·검색.
 * 원문을 먼저 저장하고 색인은 뒤따라 실행하므로, 색인이 실패하거나 지워져도 원문에서 다시 만들 수 있음.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class KnowledgeLibraryService(
    private val store: KnowledgeDocumentStorePort,
    private val index: KnowledgePort,
    private val clock: Clock,
) :
    SearchKnowledgeUseCase,
    BrowseKnowledgeUseCase,
    RegisterKnowledgeUseCase,
    ReviseKnowledgeUseCase,
    MaintainKnowledgeIndexUseCase {
    // 색인 실행이 겹치면 같은 문서를 두 번 색인하고, 출처 삭제와 겹치면 지운 문서가 되살아나므로 한 번에 하나만 실행함
    private val indexing = ReentrantLock()

    override fun search(query: KnowledgeQuery): List<KnowledgeHit> = index.search(query)

    override fun recent(
        reader: UserId,
        symbol: Symbol,
        docTypes: Set<DocType>,
        limit: Int,
    ): List<KnowledgeHit> =
        index.search(
            KnowledgeQuery(
                text = "",
                reader = reader,
                asOf = clock.instant(),
                symbols = setOf(symbol),
                docTypes = docTypes,
                topK = limit,
            )
        )

    override fun find(
        reader: UserId,
        text: String,
        docTypes: Set<DocType>,
        limit: Int,
    ): List<KnowledgeHit> =
        index.search(
            KnowledgeQuery(
                text = text,
                reader = reader,
                asOf = clock.instant(),
                scopes = KnowledgeScope.entries.toSet(),
                docTypes = docTypes,
                topK = limit,
            )
        )

    override fun register(document: KnowledgeDocument) = store.save(document)

    override fun replaceText(id: DocumentId, text: String) {
        // 색인 실행이 옛 본문을 읽은 뒤 색인했다고 적으면 새 본문이 색인되지 않으므로, 색인 실행과 같은 잠금 안에서 바꿈
        indexing.lock()
        try {
            store.replaceText(id, text)
        } finally {
            indexing.unlock()
        }
    }

    override fun purgeSource(source: String) {
        // 색인 실행이 방금 읽어 둔 묶음을 삭제 뒤에 다시 색인하지 못하게, 색인 실행과 같은 잠금 안에서 지움
        indexing.lock()
        try {
            // 색인에서 먼저 빼면 중간에 멈춰도 검색에는 나오지 않고, 다시 실행하면 원문까지 지워짐
            index.removeBySource(source)
            store.deleteBySource(source)
        } finally {
            indexing.unlock()
        }
    }

    override fun requestReindex() = store.resetIndexed()

    override fun indexPending() {
        if (!indexing.tryLock()) return
        try {
            requeueIfIndexWasLost()
            repeat(MAX_BATCHES_PER_RUN) { if (!indexNextBatch()) return }
        } catch (e: KnowledgeIndexFailureException) {
            log.warn("지식 색인에 실패했다({}). 남은 문서는 다음 실행에서 다시 시도한다", e.message)
        } finally {
            indexing.unlock()
        }
    }

    // 색인 폴더가 지워졌거나 필드 구성이 바뀌어 비워졌으면 색인했다고 적어 둔 문서를 모두 다시 대기로 돌림
    private fun requeueIfIndexWasLost() {
        if (index.status().chunkCount == 0 && store.indexedCount() > 0) {
            log.info("지식 색인이 비어 있어 모든 문서를 다시 색인한다")
            store.resetIndexed()
        }
    }

    private fun indexNextBatch(): Boolean {
        val batch = store.pending(BATCH_SIZE)
        if (batch.isEmpty()) return false
        index.index(batch)
        store.markIndexed(batch.map { it.id }, clock.instant())
        return batch.size == BATCH_SIZE
    }

    companion object {
        private const val BATCH_SIZE = 50
        private const val MAX_BATCHES_PER_RUN = 20
        private val log = LoggerFactory.getLogger(KnowledgeLibraryService::class.java)
    }
}
