package banghak.stock.engine.adapter.out.lucene

import banghak.stock.core.domain.error.KnowledgeIndexFailureException
import banghak.stock.core.domain.knowledge.Corpus
import banghak.stock.core.domain.knowledge.DocType
import banghak.stock.core.domain.knowledge.DocumentId
import banghak.stock.core.domain.knowledge.IndexStatus
import banghak.stock.core.domain.knowledge.KnowledgeDocument
import banghak.stock.core.domain.knowledge.KnowledgeHit
import banghak.stock.core.domain.knowledge.KnowledgeQuery
import banghak.stock.core.domain.knowledge.KnowledgeScope
import banghak.stock.core.domain.knowledge.SourceGrade
import banghak.stock.core.domain.knowledge.TextChunker
import banghak.stock.core.port.KnowledgePort
import banghak.stock.shared.config.RuntimeProfiles
import banghak.stock.shared.config.StockholmProperties
import jakarta.annotation.PreDestroy
import java.io.IOException
import java.nio.file.Files
import java.time.Instant
import org.apache.lucene.analysis.Analyzer
import org.apache.lucene.analysis.ko.KoreanAnalyzer
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute
import org.apache.lucene.document.Document
import org.apache.lucene.document.Field
import org.apache.lucene.document.LongPoint
import org.apache.lucene.document.NumericDocValuesField
import org.apache.lucene.document.StoredField
import org.apache.lucene.document.StringField
import org.apache.lucene.document.TextField
import org.apache.lucene.index.IndexWriter
import org.apache.lucene.index.IndexWriterConfig
import org.apache.lucene.index.Term
import org.apache.lucene.search.BooleanClause.Occur
import org.apache.lucene.search.BooleanQuery
import org.apache.lucene.search.BoostQuery
import org.apache.lucene.search.IndexSearcher
import org.apache.lucene.search.MatchAllDocsQuery
import org.apache.lucene.search.Query
import org.apache.lucene.search.ScoreDoc
import org.apache.lucene.search.SearcherManager
import org.apache.lucene.search.Sort
import org.apache.lucene.search.SortField
import org.apache.lucene.search.TermInSetQuery
import org.apache.lucene.search.TermQuery
import org.apache.lucene.store.AlreadyClosedException
import org.apache.lucene.store.FSDirectory
import org.apache.lucene.util.BytesRef
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component

/**
 * Lucene에 둔 지식 색인(한국어 형태소 분석 + BM25).
 * 문서를 조각으로 나눠 조각마다 Lucene 문서 하나로 넣고, 검색 결과는 문서마다 가장 잘 맞은 조각 하나로 묶음.
 * 기준 시점·범위·읽는 사람 필터는 질의를 만드는 이 클래스가 항상 붙이므로 호출한 쪽이 빠뜨릴 수 없음.
 * IndexWriter는 한 폴더에 하나만 열 수 있어 이 빈이 유일한 작성자임.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class LuceneKnowledgeIndex(properties: StockholmProperties) : KnowledgePort {
    private val analyzer: Analyzer = KoreanAnalyzer()
    private val writer: IndexWriter
    private val searchers: SearcherManager

    init {
        val folder = properties.dataDir.resolve(INDEX_FOLDER)
        Files.createDirectories(folder)
        writer = IndexWriter(FSDirectory.open(folder), IndexWriterConfig(analyzer))
        searchers =
            try {
                discardIfSchemaChanged()
                SearcherManager(writer, null)
            } catch (e: IOException) {
                // 여는 도중에 실패하면 쓰기 잠금이 남지 않게 닫고 실패를 알림
                writer.close()
                throw e
            }
    }

    override fun search(query: KnowledgeQuery): List<KnowledgeHit> = guarded {
        val terms = termsOf(query.text)
        // 글자는 있는데 검색할 낱말이 하나도 없으면(문장부호뿐) 전부를 돌려주지 않고 빈 결과로 답함
        if (query.text.isNotBlank() && terms.isEmpty()) return@guarded emptyList()
        withSearcher { searcher -> currentDocumentsOf(searcher, query, terms) }
    }

    override fun index(documents: List<KnowledgeDocument>) = guarded {
        documents.forEach { document ->
            writer.updateDocuments(Term(DOC_ID, document.id.value), chunkDocumentsOf(document))
        }
        commit()
    }

    override fun remove(ids: List<DocumentId>) = guarded {
        if (ids.isEmpty()) return@guarded
        writer.deleteDocuments(*ids.map { Term(DOC_ID, it.value) }.toTypedArray())
        commit()
    }

    override fun removeBySource(source: String) = guarded {
        writer.deleteDocuments(
            BooleanQuery.Builder()
                .add(TermQuery(Term(SOURCE, source)), Occur.FILTER)
                .add(TermQuery(Term(SCOPE, KnowledgeScope.PUBLIC.name)), Occur.FILTER)
                .build()
        )
        commit()
    }

    override fun status(): IndexStatus = guarded {
        withSearcher { IndexStatus(it.indexReader.numDocs(), SCHEMA_VERSION) }
    }

    @PreDestroy
    fun close() {
        try {
            searchers.close()
        } finally {
            writer.close()
        }
    }

    // 필드 구성이 바뀐 옛 색인은 읽을 수 없으므로 비움.
    // 원문에서 다시 색인하면 됨
    private fun discardIfSchemaChanged() {
        val stored = writer.liveCommitData?.firstOrNull { it.key == SCHEMA_KEY }?.value
        if (stored != SCHEMA_VERSION.toString()) writer.deleteAll()
        commitWriter()
    }

    private fun commit() {
        commitWriter()
        searchers.maybeRefreshBlocking()
    }

    private fun commitWriter() {
        writer.setLiveCommitData(mapOf(SCHEMA_KEY to SCHEMA_VERSION.toString()).entries)
        writer.commit()
    }

    // 긴 문서는 조각이 많아 후보를 혼자 차지할 수 있고 낡은 판본은 결과에서 빠짐.
    // 문서 수가 모자라면 남은 조각이 없을 때까지 후보를 늘려 다시 찾음.
    private fun currentDocumentsOf(
        searcher: IndexSearcher,
        query: KnowledgeQuery,
        terms: List<String>,
    ): List<KnowledgeHit> {
        val lucene = filteredQueryOf(query, terms)
        var limit = query.topK * OVERFETCH
        while (true) {
            val chunks = topChunks(searcher, lucene, terms, limit)
            val candidates = bestChunkPerDocument(searcher, chunks)
            val superseded = supersededAsOf(searcher, query, candidates.map { it.documentId })
            val hits = candidates.filterNot { it.documentId in superseded }
            if (hits.size >= query.topK || chunks.size < limit) return hits.take(query.topK)
            limit *= CANDIDATE_GROWTH
        }
    }

    private fun filteredQueryOf(query: KnowledgeQuery, terms: List<String>): Query {
        val lucene = BooleanQuery.Builder()
        lucene.add(
            if (terms.isEmpty()) MatchAllDocsQuery.INSTANCE else textQuery(terms),
            Occur.MUST,
        )
        lucene.add(visibleTo(query), Occur.FILTER)
        lucene.add(seenWithin(query.from, query.asOf), Occur.FILTER)
        if (query.symbols.isNotEmpty())
            lucene.add(anyOf(SYMBOL, query.symbols.map { it.toString() }), Occur.FILTER)
        if (query.docTypes.isNotEmpty())
            lucene.add(anyOf(DOC_TYPE, query.docTypes.map { it.name }), Occur.FILTER)
        return lucene.build()
    }

    // 낱말이 없으면 점수가 모두 같으므로 최근 수집순으로 받음
    private fun topChunks(
        searcher: IndexSearcher,
        lucene: Query,
        terms: List<String>,
        limit: Int,
    ): Array<ScoreDoc> =
        if (terms.isEmpty()) searcher.search(lucene, limit, NEWEST_FIRST).scoreDocs
        else searcher.search(lucene, limit).scoreDocs

    private fun textQuery(terms: List<String>): Query {
        val any = BooleanQuery.Builder()
        terms.distinct().forEach { term ->
            any.add(TermQuery(Term(TEXT, term)), Occur.SHOULD)
            any.add(BoostQuery(TermQuery(Term(TITLE, term)), TITLE_BOOST), Occur.SHOULD)
        }
        return any.build()
    }

    /** 공용·가족 문서는 누구나, 개인 문서는 읽는 사람 본인의 것만 보이게 하는 필터. */
    private fun visibleTo(query: KnowledgeQuery): Query {
        val visible = BooleanQuery.Builder()
        query.scopes.forEach { scope ->
            val inScope = TermQuery(Term(SCOPE, scope.name))
            visible.add(
                if (scope == KnowledgeScope.USER) ownedBy(inScope, query.reader.value) else inScope,
                Occur.SHOULD,
            )
        }
        return visible.build()
    }

    private fun ownedBy(inScope: Query, userId: String): Query =
        BooleanQuery.Builder()
            .add(inScope, Occur.FILTER)
            .add(TermQuery(Term(USER_ID, userId)), Occur.FILTER)
            .build()

    // 기준 시점 뒤에 수집한 문서는 그 시점에는 알 수 없던 것이므로 항상 제외함(경계 포함: 정확히 그 시각에 본 문서는 보임)
    private fun seenWithin(from: Instant?, asOf: Instant): Query =
        LongPoint.newRangeQuery(
            FIRST_SEEN,
            from?.toEpochMilli() ?: Long.MIN_VALUE,
            asOf.toEpochMilli(),
        )

    private fun anyOf(field: String, values: List<String>): Query =
        TermInSetQuery(field, values.map { BytesRef(it) })

    private fun bestChunkPerDocument(
        searcher: IndexSearcher,
        scoreDocs: Array<ScoreDoc>,
    ): List<KnowledgeHit> {
        val stored = searcher.storedFields()
        return scoreDocs
            .map { hitOf(stored.document(it.doc), it.score) }
            .distinctBy { it.documentId }
    }

    /** 후보 중에서, 기준 시점까지 수집된 정정본이 있어 이미 낡은 판본이 된 문서를 찾음. */
    private fun supersededAsOf(
        searcher: IndexSearcher,
        query: KnowledgeQuery,
        candidates: List<DocumentId>,
    ): Set<DocumentId> {
        if (candidates.isEmpty()) return emptySet()
        val newer =
            BooleanQuery.Builder()
                .add(anyOf(SUPERSEDES, candidates.map { it.value }), Occur.FILTER)
                .add(seenWithin(null, query.asOf), Occur.FILTER)
                .add(visibleTo(query), Occur.FILTER)
                .build()
        val stored = searcher.storedFields()
        return searcher
            .search(newer, MAX_SUPERSEDING)
            .scoreDocs
            .map { DocumentId(stored.document(it.doc).get(SUPERSEDES)) }
            .toSet()
    }

    private fun chunkDocumentsOf(document: KnowledgeDocument): List<Document> {
        val chunks = TextChunker.chunk(document.text).ifEmpty { listOf("") }
        return chunks.map { chunk -> chunkDocumentOf(document, chunk) }
    }

    private fun chunkDocumentOf(document: KnowledgeDocument, chunk: String): Document {
        val lucene = Document()
        lucene.add(StringField(DOC_ID, document.id.value, Field.Store.YES))
        lucene.add(StringField(SCOPE, document.corpus.scope.name, Field.Store.NO))
        (document.corpus as? Corpus.Personal)?.let {
            lucene.add(StringField(USER_ID, it.owner.value, Field.Store.NO))
        }
        lucene.add(StringField(DOC_TYPE, document.docType.name, Field.Store.YES))
        lucene.add(StringField(SOURCE, document.source, Field.Store.YES))
        lucene.add(StoredField(GRADE, document.grade.name))
        document.symbols.forEach { lucene.add(StringField(SYMBOL, it.toString(), Field.Store.NO)) }
        document.supersedes?.let { lucene.add(StringField(SUPERSEDES, it.value, Field.Store.YES)) }
        document.url?.let { lucene.add(StoredField(URL, it)) }
        lucene.add(LongPoint(FIRST_SEEN, document.firstSeenAt.toEpochMilli()))
        lucene.add(NumericDocValuesField(FIRST_SEEN, document.firstSeenAt.toEpochMilli()))
        lucene.add(StoredField(FIRST_SEEN_STORED, document.firstSeenAt.toEpochMilli()))
        lucene.add(StoredField(PUBLISHED, document.publishedAt.toEpochMilli()))
        lucene.add(TextField(TITLE, document.title, Field.Store.YES))
        // 조각만 떼어 놓으면 어느 문서의 것인지 사라지므로 제목을 머리말로 붙여 분석함
        lucene.add(TextField(TEXT, "${document.title}\n$chunk", Field.Store.NO))
        lucene.add(StoredField(EXCERPT, chunk))
        return lucene
    }

    private fun hitOf(stored: Document, score: Float) =
        KnowledgeHit(
            documentId = DocumentId(stored.get(DOC_ID)),
            docType = DocType.valueOf(stored.get(DOC_TYPE)),
            grade = SourceGrade.valueOf(stored.get(GRADE)),
            source = stored.get(SOURCE),
            title = stored.get(TITLE),
            excerpt = stored.get(EXCERPT),
            url = stored.get(URL),
            publishedAt = Instant.ofEpochMilli(stored.getField(PUBLISHED).numericValue().toLong()),
            firstSeenAt =
                Instant.ofEpochMilli(stored.getField(FIRST_SEEN_STORED).numericValue().toLong()),
            score = if (score.isNaN()) 0.0 else score.toDouble(),
        )

    private fun termsOf(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val terms = mutableListOf<String>()
        analyzer.tokenStream(TEXT, text).use { stream ->
            val term = stream.addAttribute(CharTermAttribute::class.java)
            stream.reset()
            while (stream.incrementToken()) terms += term.toString()
            stream.end()
        }
        return terms
    }

    private fun <T> withSearcher(block: (IndexSearcher) -> T): T {
        val searcher = searchers.acquire()
        try {
            return block(searcher)
        } finally {
            searchers.release(searcher)
        }
    }

    private fun <T> guarded(block: () -> T): T =
        try {
            block()
        } catch (e: IOException) {
            throw KnowledgeIndexFailureException("지식 색인을 읽거나 쓰지 못했습니다(${e::class.simpleName})", e)
        } catch (e: AlreadyClosedException) {
            // 디스크가 가득 차는 등의 치명 오류 뒤에는 Lucene이 작성기를 닫아 버림.
            // 데몬을 다시 켜야 회복됨
            throw KnowledgeIndexFailureException("지식 색인이 닫혀 있습니다. 데몬을 다시 시작하세요", e)
        }

    companion object {
        private const val INDEX_FOLDER = "index/knowledge"
        private const val SCHEMA_KEY = "schemaVersion"

        // 필드 구성을 바꾸면 올릴 것.
        // 값이 다른 옛 색인은 기동할 때 비우고 다시 만듦
        private const val SCHEMA_VERSION = 1
        private const val DOC_ID = "docId"
        private const val SCOPE = "scope"
        private const val USER_ID = "userId"
        private const val DOC_TYPE = "docType"
        private const val SOURCE = "source"
        private const val GRADE = "grade"
        private const val SYMBOL = "symbol"
        private const val SUPERSEDES = "supersedes"
        private const val URL = "url"
        private const val FIRST_SEEN = "firstSeenAt"
        private const val FIRST_SEEN_STORED = "firstSeenAtStored"
        private const val PUBLISHED = "publishedAt"
        private const val TITLE = "title"
        private const val TEXT = "text"
        private const val EXCERPT = "excerpt"
        private const val TITLE_BOOST = 2f

        // 한 문서의 여러 조각이 상위를 차지하거나 정정으로 빠지는 몫을 감안해 넉넉히 받음
        private const val OVERFETCH = 5
        private const val CANDIDATE_GROWTH = 4
        private const val MAX_SUPERSEDING = 1_000
        private val NEWEST_FIRST = Sort(SortField(FIRST_SEEN, SortField.Type.LONG, true))
    }
}
