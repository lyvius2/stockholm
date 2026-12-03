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
}

interface KrDividendDecisionRepository : JpaRepository<KrDividendDecisionEntity, String> {
    @Query(
        "select d from KrDividendDecisionEntity d where d.corpCode = :corpCode order by d.receiptNo"
    )
    fun findByCorp(@Param("corpCode") corpCode: String): List<KrDividendDecisionEntity>
}
