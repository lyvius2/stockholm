package banghak.stock.engine.adapter.out.persistence.repository

import banghak.stock.engine.adapter.out.persistence.entity.IndexStatusEntity
import banghak.stock.engine.adapter.out.persistence.entity.KnowledgeDocumentEntity
import banghak.stock.engine.adapter.out.persistence.entity.KnowledgeSymbolEntity
import banghak.stock.engine.adapter.out.persistence.entity.KnowledgeSymbolKey
import banghak.stock.engine.adapter.out.persistence.entity.KrDisclosureEntity
import banghak.stock.engine.adapter.out.persistence.entity.KrDividendDecisionEntity
import java.time.Instant
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface KnowledgeDocumentRepository : JpaRepository<KnowledgeDocumentEntity, String> {
    // 출처 단위 삭제는 공용 문서에만 적용함(색인 쪽 삭제와 같은 범위).
    // 가족·개인 문서는 지우지 않음
    @Modifying
    @Query(
        "delete from KnowledgeDocumentEntity d " +
            "where d.source = :source and d.scope = 'PUBLIC' and d.userId is null"
    )
    fun deleteShared(@Param("source") source: String): Int

    // 본문 보강은 공용 문서(공시)에만 하므로 개인·가족 문서는 식별자가 같아도 바뀌지 않게 함
    @Modifying
    @Query(
        "update KnowledgeDocumentEntity d set d.rawText = :text, d.contentHash = :hash " +
            "where d.documentId = :documentId and d.scope = 'PUBLIC' and d.userId is null"
    )
    fun replaceText(
        @Param("documentId") documentId: String,
        @Param("text") text: String,
        @Param("hash") hash: String,
    ): Int
}

interface KnowledgeSymbolRepository : JpaRepository<KnowledgeSymbolEntity, KnowledgeSymbolKey> {
    @Query("select s from KnowledgeSymbolEntity s where s.key.documentId in :documentIds")
    fun findLinks(
        @Param("documentIds") documentIds: Collection<String>
    ): List<KnowledgeSymbolEntity>
}

interface IndexStatusRepository : JpaRepository<IndexStatusEntity, String> {
    @Query(
        "select s.documentId from IndexStatusEntity s where s.bm25IndexedAt is null order by s.documentId"
    )
    fun findPending(limit: Limit): List<String>

    @Query("select count(s) from IndexStatusEntity s where s.bm25IndexedAt is not null")
    fun countIndexed(): Long

    @Modifying
    @Query(
        "update IndexStatusEntity s set s.bm25IndexedAt = :at where s.documentId in :documentIds"
    )
    fun markIndexed(
        @Param("documentIds") documentIds: Collection<String>,
        @Param("at") at: Instant,
    ): Int

    @Modifying
    @Query("update IndexStatusEntity s set s.bm25IndexedAt = null")
    fun resetIndexed(): Int

    @Modifying
    @Query("update IndexStatusEntity s set s.bm25IndexedAt = null where s.documentId = :documentId")
    fun requeue(@Param("documentId") documentId: String): Int
}

interface KrDisclosureRepository : JpaRepository<KrDisclosureEntity, String> {
    @Query("select d.receiptNo from KrDisclosureEntity d where d.receiptNo in :receiptNos")
    fun findKnown(@Param("receiptNos") receiptNos: Collection<String>): List<String>

    @Query("select max(d.receivedOn) from KrDisclosureEntity d") fun findLatestDay(): String?

    @Query("select d from KrDisclosureEntity d where d.corpCode = :corpCode order by d.receiptNo")
    fun findByCorp(@Param("corpCode") corpCode: String): List<KrDisclosureEntity>

    @Query(
        "select d from KrDisclosureEntity d where d.stockCode = :stockCode " +
            "order by d.receiptNo desc"
    )
    fun findByStock(@Param("stockCode") stockCode: String, limit: Limit): List<KrDisclosureEntity>

    @Query("select d from KrDisclosureEntity d where d.supersedes in :receiptNos")
    fun findCorrections(
        @Param("receiptNos") receiptNos: Collection<String>
    ): List<KrDisclosureEntity>

    @Query("select d from KrDisclosureEntity d where d.category = 'UNCLASSIFIED'")
    fun findUnclassified(): List<KrDisclosureEntity>

    @Modifying
    @Query(
        "update KrDisclosureEntity d set d.category = :category " +
            "where d.receiptNo in :receiptNos"
    )
    fun recategorize(
        @Param("receiptNos") receiptNos: Collection<String>,
        @Param("category") category: String,
    ): Int

    // 한 번도 받아 보지 않은 공시와, 받지 못했지만 다시 받을 때가 된 공시
    @Query(
        "select d from KrDisclosureEntity d " +
            "where d.stockCode is not null and d.category in :categories " +
            "and (d.bodyStatus is null or (d.bodyStatus = 'FAILED' " +
            "and d.bodyAttempts < :maxAttempts and d.bodyTriedAt < :retryBefore)) " +
            "order by d.receiptNo desc"
    )
    fun findAwaitingBody(
        @Param("categories") categories: Collection<String>,
        @Param("maxAttempts") maxAttempts: Int,
        @Param("retryBefore") retryBefore: Instant,
        limit: Limit,
    ): List<KrDisclosureEntity>

    @Modifying
    @Query(
        "update KrDisclosureEntity d set d.bodyStatus = :status, " +
            "d.bodyAttempts = d.bodyAttempts + 1, d.bodyTriedAt = :at where d.receiptNo = :receiptNo"
    )
    fun recordBody(
        @Param("receiptNo") receiptNo: String,
        @Param("status") status: String,
        @Param("at") at: Instant,
    ): Int
}

interface KrDividendDecisionRepository : JpaRepository<KrDividendDecisionEntity, String> {
    @Query(
        "select d from KrDividendDecisionEntity d where d.corpCode = :corpCode order by d.receiptNo"
    )
    fun findByCorp(@Param("corpCode") corpCode: String): List<KrDividendDecisionEntity>
}
