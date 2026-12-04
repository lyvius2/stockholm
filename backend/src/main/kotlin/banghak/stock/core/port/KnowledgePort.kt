package banghak.stock.core.port

import banghak.stock.core.domain.knowledge.DocumentId
import banghak.stock.core.domain.knowledge.IndexStatus
import banghak.stock.core.domain.knowledge.KnowledgeDocument
import banghak.stock.core.domain.knowledge.KnowledgeHit
import banghak.stock.core.domain.knowledge.KnowledgeQuery

/**
 * 지식 검색 색인.
 * 색인은 원문 저장소에서 언제든 다시 만들 수 있는 파생물임.
 */
interface KnowledgePort {
    /**
     * 기준 시점까지 수집한 문서 중 질의와 맞는 것을 돌려줌.
     * 개인 문서는 읽는 사람의 것만, 정정된 문서는 그 시점에 유효했던 판본만 나옴.
     */
    fun search(query: KnowledgeQuery): List<KnowledgeHit>

    /**
     * 문서를 색인에 넣음.
     * 이미 있는 문서는 새 내용으로 바꿈.
     */
    fun index(documents: List<KnowledgeDocument>)

    fun remove(ids: List<DocumentId>)

    /**
     * 한 출처의 문서를 모두 뺌.
     * 출처와의 약관이 바뀌었을 때 사용함.
     */
    fun removeBySource(source: String)

    fun status(): IndexStatus
}

/**
 * 지식 문서의 원문 저장소.
 * 색인을 다시 만들 때의 출처이므로 색인보다 먼저 기록함.
 */
interface KnowledgeDocumentStorePort {
    /**
     * 문서를 저장하고 색인 대기로 표시함.
     * 이미 있는 문서는 바꾸지 않음.
     */
    fun save(document: KnowledgeDocument)

    fun find(id: DocumentId): KnowledgeDocument?

    /**
     * 이미 있는 공용 문서의 본문을 바꾸고 다시 색인 대기로 표시함.
     * 제목만 먼저 등록한 공시에 원문을 채울 때 사용함.
     * 없는 문서와 개인·가족 문서는 바꾸지 않음.
     */
    fun replaceText(id: DocumentId, text: String)

    /** 아직 색인하지 않은 문서를 오래된 것부터 돌려줌. */
    fun pending(limit: Int): List<KnowledgeDocument>

    fun markIndexed(ids: List<DocumentId>, at: java.time.Instant)

    /** 색인한 적이 있는 문서의 수. */
    fun indexedCount(): Long

    /**
     * 모든 문서를 색인 대기로 되돌림.
     * 색인을 처음부터 다시 만들 때 사용함.
     */
    fun resetIndexed()

    /** 한 출처의 공용 문서를 모두 지움. */
    fun deleteBySource(source: String)
}
