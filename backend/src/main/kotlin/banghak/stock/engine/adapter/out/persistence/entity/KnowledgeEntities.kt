package banghak.stock.engine.adapter.out.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.io.Serializable
import java.math.BigDecimal
import java.time.Instant

@Entity
@Table(name = "knowledge_document")
class KnowledgeDocumentEntity(
    @Id @Column(name = "document_id") val documentId: String,
    @Column(nullable = false) val scope: String,
    @Column(name = "user_id") val userId: String?,
    @Column(name = "doc_type", nullable = false) val docType: String,
    @Column(nullable = false) val grade: String,
    @Column(nullable = false) val source: String,
    @Column val url: String?,
    @Column(nullable = false) val title: String,
    @Column(name = "published_at", nullable = false) val publishedAt: Instant,
    @Column(name = "first_seen_at", nullable = false) val firstSeenAt: Instant,
    @Column(nullable = false) val backfilled: Boolean,
    @Column(name = "content_hash", nullable = false) val contentHash: String,
    @Column(name = "supersedes_id") val supersedesId: String?,
    @Column(name = "raw_text") val rawText: String?,
    @Column(name = "created_at", nullable = false) val createdAt: Instant,
)

@Embeddable
data class KnowledgeSymbolKey(
    @Column(name = "document_id") val documentId: String,
    @Column(name = "market") val market: String,
    @Column(name = "code") val code: String,
) : Serializable

@Entity
@Table(name = "knowledge_symbol")
class KnowledgeSymbolEntity(
    @EmbeddedId val key: KnowledgeSymbolKey,
    @Column(nullable = false) val basis: String,
)

@Entity
@Table(name = "index_status")
class IndexStatusEntity(
    @Id @Column(name = "document_id") val documentId: String,
    @Column(name = "bm25_indexed_at") var bm25IndexedAt: Instant?,
)

@Entity
@Table(name = "kr_disclosure")
class KrDisclosureEntity(
    @Id @Column(name = "rcept_no") val receiptNo: String,
    @Column(name = "corp_code", nullable = false) val corpCode: String,
    @Column(name = "corp_name", nullable = false) val corpName: String,
    @Column(name = "stock_code") val stockCode: String?,
    @Column(name = "report_nm", nullable = false) val reportName: String,
    @Column(name = "flr_nm", nullable = false) val filerName: String,
    @Column(name = "rcept_dt", nullable = false) val receivedOn: String,
    @Column(name = "rm", nullable = false) val remark: String,
    @Column(nullable = false) val category: String,
    @Column(name = "supersedes_rcept_no") val supersedes: String?,
    @Column(name = "first_seen_at", nullable = false) val firstSeenAt: Instant,
    @Column(name = "document_id") val documentId: String?,
    @Column(name = "body_status") val bodyStatus: String? = null,
    @Column(name = "body_attempts", nullable = false) val bodyAttempts: Int = 0,
    @Column(name = "body_tried_at") val bodyTriedAt: Instant? = null,
)

@Entity
@Table(name = "kr_dividend_decision")
class KrDividendDecisionEntity(
    @Id @Column(name = "rcept_no") val receiptNo: String,
    @Column(name = "corp_code", nullable = false) val corpCode: String,
    @Column(name = "rcept_dt", nullable = false) val receivedOn: String,
    @Column(nullable = false) val kind: String,
    @Column(name = "record_date") val recordDate: String?,
    @Column(name = "payment_date") val payableOn: String?,
    @Column(name = "common_per_share") val commonPerShare: BigDecimal?,
    @Column(name = "preferred_per_share") val preferredPerShare: BigDecimal?,
    @Column(nullable = false) val currency: String,
    @Column(name = "first_seen_at", nullable = false) val firstSeenAt: Instant,
)
