package banghak.stock.core.domain.knowledge

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.market.Symbol
import java.time.Instant

/**
 * 지식 검색 질의.
 * 기준 시점과 읽는 사람은 빠뜨릴 수 없게 필수 인자로 둠.
 *
 * @param text 자연어 질의. 비어 있으면 조건에 맞는 문서를 최근 수집순으로 돌려줌
 * @param reader 읽는 사람. 개인 문서는 이 사람의 것만 검색됨
 * @param asOf 기준 시점. 이 시각까지 우리가 수집한 문서만 검색됨
 * @param scopes 검색할 범위
 * @param symbols 비어 있지 않으면 이 종목에 이어진 문서만
 * @param docTypes 비어 있지 않으면 이 유형의 문서만
 * @param from 있으면 이 시각 이후에 수집한 문서만
 * @param topK 돌려줄 문서 수
 */
data class KnowledgeQuery(
    val text: String,
    val reader: UserId,
    val asOf: Instant,
    val scopes: Set<KnowledgeScope> = setOf(KnowledgeScope.PUBLIC),
    val symbols: Set<Symbol> = emptySet(),
    val docTypes: Set<DocType> = emptySet(),
    val from: Instant? = null,
    val topK: Int = DEFAULT_TOP_K,
) {
    init {
        if (scopes.isEmpty()) throw InvalidValueException("검색할 범위를 하나 이상 골라야 합니다")
        if (topK !in 1..MAX_TOP_K) throw InvalidValueException("검색 건수는 1~${MAX_TOP_K}건이어야 합니다")
        if (from != null && from.isAfter(asOf))
            throw InvalidValueException("검색 시작 시각이 기준 시점보다 늦습니다")
    }

    companion object {
        const val DEFAULT_TOP_K = 10
        const val MAX_TOP_K = 50
    }
}

/**
 * 검색 결과 한 건.
 * 문서마다 질의와 가장 잘 맞는 조각 하나를 실음.
 *
 * @param excerpt 질의와 맞은 본문 조각
 * @param score 검색 엔진이 매긴 점수. 같은 질의 안에서만 비교할 수 있음
 */
data class KnowledgeHit(
    val documentId: DocumentId,
    val docType: DocType,
    val grade: SourceGrade,
    val source: String,
    val title: String,
    val excerpt: String,
    val url: String?,
    val publishedAt: Instant,
    val firstSeenAt: Instant,
    val score: Double,
)

/**
 * 색인의 현재 상태.
 *
 * @param chunkCount 색인에 든 조각 수. 0이면 색인이 비어 있어 다시 만들어야 함
 */
data class IndexStatus(val chunkCount: Int, val schemaVersion: Int)
