package banghak.stock.engine.adapter.`in`.web.knowledge

import banghak.stock.core.domain.account.Principal
import banghak.stock.core.domain.knowledge.SymbolNews
import banghak.stock.core.usecase.BrowseSymbolNewsUseCase
import banghak.stock.engine.adapter.`in`.web.common.SymbolDto
import banghak.stock.shared.config.RuntimeProfiles
import com.fasterxml.jackson.annotation.JsonProperty
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class SymbolNewsResponse(
    val hits: List<KnowledgeHitDto>,
    @get:JsonProperty("isDelayed") val isDelayed: Boolean,
) {
    companion object {
        fun of(news: SymbolNews) =
            SymbolNewsResponse(news.hits.map(KnowledgeHitDto::of), news.isDelayed)
    }
}

/** 종목 서랍의 뉴스 목록(F12). */
@RestController
@RequestMapping("/news")
@Profile(RuntimeProfiles.ENGINE)
class NewsController(private val news: BrowseSymbolNewsUseCase) {
    @GetMapping
    fun ofSymbol(
        principal: Principal,
        @RequestParam market: String,
        @RequestParam code: String,
        @RequestParam(defaultValue = DEFAULT_LIMIT) limit: Int,
    ): SymbolNewsResponse =
        SymbolNewsResponse.of(
            news.news(principal.userId, SymbolDto(market, code).toSymbol(), limit)
        )

    companion object {
        private const val DEFAULT_LIMIT = "30"
    }
}
