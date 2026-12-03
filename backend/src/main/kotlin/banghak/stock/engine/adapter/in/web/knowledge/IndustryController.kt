package banghak.stock.engine.adapter.`in`.web.knowledge

import banghak.stock.core.domain.error.NotFoundException
import banghak.stock.core.domain.market.IndustryPeer
import banghak.stock.core.domain.market.StockIndustry
import banghak.stock.core.usecase.BrowseIndustryUseCase
import banghak.stock.engine.adapter.`in`.web.common.MoneyDto
import banghak.stock.engine.adapter.`in`.web.common.SymbolDto
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class IndustryPeerDto(
    val symbol: SymbolDto,
    val name: String,
    val marketCap: MoneyDto,
    val close: MoneyDto,
    val dayChange: String?,
) {
    companion object {
        fun of(peer: IndustryPeer) =
            IndustryPeerDto(
                symbol = SymbolDto.of(peer.symbol),
                name = peer.name,
                marketCap = MoneyDto.of(peer.marketCap),
                close = MoneyDto.of(peer.close),
                dayChange = peer.dayChange?.ratio?.toPlainString(),
            )
    }
}

data class IndustryResponse(
    val symbol: SymbolDto,
    val industryCode: String,
    val industryName: String,
    val asOf: String,
    val rank: Int,
    val memberCount: Int,
    val stockReturn: String?,
    val industryReturn: String?,
    val excessReturn: String?,
    val peers: List<IndustryPeerDto>,
) {
    companion object {
        fun of(view: StockIndustry): IndustryResponse {
            val standing = view.standing
            return IndustryResponse(
                symbol = SymbolDto.of(view.symbol),
                industryCode = standing.industry.code,
                industryName = standing.industry.name,
                asOf = standing.asOf.toString(),
                rank = standing.rank,
                memberCount = standing.memberCount,
                stockReturn = standing.stockReturn?.ratio?.toPlainString(),
                industryReturn = standing.industryReturn?.ratio?.toPlainString(),
                excessReturn = standing.excessReturn?.ratio?.toPlainString(),
                peers = view.peers.map(IndustryPeerDto::of),
            )
        }
    }
}

/**
 * 종목의 산업군과 관련 종목(F15).
 * 공용 자료라 로그인한 누구에게나 같은 값을 줌.
 */
@RestController
@RequestMapping("/fundamentals")
@Profile(RuntimeProfiles.ENGINE)
class IndustryController(private val industries: BrowseIndustryUseCase) {
    @GetMapping("/industry")
    fun industry(@RequestParam market: String, @RequestParam code: String): IndustryResponse =
        IndustryResponse.of(
            industries.industry(SymbolDto(market, code).toSymbol())
                ?: throw NotFoundException("이 종목의 산업 분류를 아직 받지 못했습니다")
        )
}
