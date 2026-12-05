package banghak.stock.engine.adapter.`in`.web.market

import banghak.stock.core.domain.market.ShortInterestReport
import banghak.stock.core.domain.market.ShortInterestView
import banghak.stock.core.usecase.BrowseShortInterestUseCase
import banghak.stock.engine.adapter.`in`.web.common.SymbolDto
import banghak.stock.shared.config.RuntimeProfiles
import com.fasterxml.jackson.annotation.JsonProperty
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class ShortInterestReportDto(
    val settlementDate: String,
    val shares: String,
    val averageDailyVolume: String?,
    val daysToCover: String?,
) {
    companion object {
        fun of(report: ShortInterestReport) =
            ShortInterestReportDto(
                report.settlementDate.toString(),
                report.shares.toPlainString(),
                report.averageDailyVolume?.toPlainString(),
                report.daysToCover?.toPlainString(),
            )
    }
}

data class ShortInterestResponse(
    val latest: ShortInterestReportDto?,
    val previousDate: String?,
    val changeFromPrevious: String?,
    val floatRatio: String?,
    val floatDate: String?,
    @get:JsonProperty("isDelayed") val isDelayed: Boolean,
) {
    companion object {
        fun of(view: ShortInterestView): ShortInterestResponse {
            val summary = view.summary
            return ShortInterestResponse(
                summary.latest?.let(ShortInterestReportDto::of),
                summary.previousDate?.toString(),
                summary.changeFromPrevious?.ratio?.toPlainString(),
                summary.floatRatio?.ratio?.toPlainString(),
                summary.floatDate?.toString(),
                view.isDelayed,
            )
        }
    }
}

/**
 * 종목 커뮤니티 서랍의 미국 수급 심리(공매도 잔고, F12).
 * 공용 데이터라 세션만 있으면 됨.
 */
@RestController
@RequestMapping("/short-interest")
@Profile(RuntimeProfiles.ENGINE)
class ShortInterestController(private val shortInterests: BrowseShortInterestUseCase) {
    @GetMapping
    fun ofSymbol(@RequestParam market: String, @RequestParam code: String): ShortInterestResponse =
        ShortInterestResponse.of(shortInterests.shortInterest(SymbolDto(market, code).toSymbol()))
}
