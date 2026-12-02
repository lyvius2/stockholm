package banghak.stock.engine.adapter.`in`.web.knowledge

import banghak.stock.core.domain.account.Principal
import banghak.stock.core.domain.knowledge.DocType
import banghak.stock.core.domain.knowledge.KnowledgeHit
import banghak.stock.core.usecase.BrowseKnowledgeUseCase
import banghak.stock.engine.adapter.`in`.web.common.SymbolDto
import banghak.stock.engine.adapter.`in`.web.common.enumOf
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Instant
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class KnowledgeHitDto(
    val documentId: String,
    val docType: String,
    val grade: String,
    val source: String,
    val title: String,
    val excerpt: String,
    val url: String?,
    val publishedAt: Instant,
    val firstSeenAt: Instant,
) {
    companion object {
        fun of(hit: KnowledgeHit) =
            KnowledgeHitDto(
                hit.documentId.value,
                hit.docType.name,
                hit.grade.name,
                hit.source,
                hit.title,
                hit.excerpt,
                hit.url,
                hit.publishedAt,
                hit.firstSeenAt,
            )
    }
}

data class KnowledgeHitsResponse(val hits: List<KnowledgeHitDto>) {
    companion object {
        fun of(hits: List<KnowledgeHit>) = KnowledgeHitsResponse(hits.map(KnowledgeHitDto::of))
    }
}

/**
 * 수집한 공시·뉴스 등의 조회와 검색.
 * 개인 자료는 세션 사용자의 것만 나옴.
 */
@RestController
@RequestMapping("/knowledge")
@Profile(RuntimeProfiles.ENGINE)
class KnowledgeController(private val knowledge: BrowseKnowledgeUseCase) {
    /**
     * 한 종목의 최근 자료.
     * [types]를 주지 않으면 모든 유형임.
     */
    @GetMapping("/recent")
    fun recent(
        principal: Principal,
        @RequestParam market: String,
        @RequestParam code: String,
        @RequestParam(required = false) types: List<String>?,
        @RequestParam(defaultValue = DEFAULT_LIMIT) limit: Int,
    ): KnowledgeHitsResponse =
        KnowledgeHitsResponse.of(
            knowledge.recent(
                principal.userId,
                SymbolDto(market, code).toSymbol(),
                docTypesOf(types),
                limit,
            )
        )

    @GetMapping("/search")
    fun search(
        principal: Principal,
        @RequestParam q: String,
        @RequestParam(required = false) types: List<String>?,
        @RequestParam(defaultValue = DEFAULT_LIMIT) limit: Int,
    ): KnowledgeHitsResponse =
        KnowledgeHitsResponse.of(knowledge.find(principal.userId, q, docTypesOf(types), limit))

    private fun docTypesOf(types: List<String>?): Set<DocType> =
        types.orEmpty().map { enumOf<DocType>(it, "문서 유형") }.toSet()

    companion object {
        private const val DEFAULT_LIMIT = "20"
    }
}
