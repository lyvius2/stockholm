package banghak.stock.engine.adapter.`in`.web.market

import banghak.stock.core.domain.market.Dated
import banghak.stock.core.domain.market.MarginLoanTrend
import banghak.stock.core.domain.market.NetBuySum
import banghak.stock.core.domain.market.TradingTrendView
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.usecase.BrowseTradingTrendUseCase
import banghak.stock.engine.adapter.`in`.web.common.SymbolDto
import banghak.stock.shared.config.RuntimeProfiles
import com.fasterxml.jackson.annotation.JsonProperty
import java.math.BigDecimal
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class NetBuySumDto(
    val investor: String,
    val latest: String?,
    val shortWindow: String?,
    val longWindow: String?,
) {
    companion object {
        fun of(sum: NetBuySum) =
            NetBuySumDto(
                sum.investor.name,
                sum.latest?.toPlainString(),
                sum.shortWindow?.toPlainString(),
                sum.longWindow?.toPlainString(),
            )
    }
}

data class DatedValueDto(val date: String, val value: String) {
    companion object {
        fun ofRatio(dated: Dated<Percent>) =
            DatedValueDto(dated.date.toString(), dated.value.ratio.toPlainString())

        fun ofVolume(dated: Dated<BigDecimal>) =
            DatedValueDto(dated.date.toString(), dated.value.toPlainString())
    }
}

data class MarginLoanDto(
    val date: String,
    val balance: String,
    val balanceRate: String?,
    val changeOverShortWindow: String?,
) {
    companion object {
        fun of(trend: MarginLoanTrend) =
            MarginLoanDto(
                trend.date.toString(),
                trend.balance.toPlainString(),
                trend.balanceRate?.ratio?.toPlainString(),
                trend.changeOverShortWindow?.ratio?.toPlainString(),
            )
    }
}

data class TradingTrendResponse(
    val latestDate: String?,
    @get:JsonProperty("isLatestProvisional") val isLatestProvisional: Boolean,
    val netBuys: List<NetBuySumDto>,
    val foreignHolding: DatedValueDto?,
    val shortSelling: DatedValueDto?,
    val marginLoan: MarginLoanDto?,
    val program: DatedValueDto?,
    @get:JsonProperty("isDelayed") val isDelayed: Boolean,
) {
    companion object {
        fun of(view: TradingTrendView): TradingTrendResponse {
            val summary = view.summary
            return TradingTrendResponse(
                summary.latestDate?.toString(),
                summary.isLatestProvisional,
                summary.netBuys.map(NetBuySumDto::of),
                summary.foreignHolding?.let(DatedValueDto::ofRatio),
                summary.shortSelling?.let(DatedValueDto::ofRatio),
                summary.marginLoan?.let(MarginLoanDto::of),
                summary.program?.let(DatedValueDto::ofVolume),
                view.isDelayed,
            )
        }
    }
}

/**
 * 종목 커뮤니티 서랍의 수급 요약(F12).
 * 공용 데이터라 세션만 있으면 됨.
 */
@RestController
@RequestMapping("/trading-trend")
@Profile(RuntimeProfiles.ENGINE)
class TradingTrendController(private val trends: BrowseTradingTrendUseCase) {
    @GetMapping
    fun ofSymbol(@RequestParam market: String, @RequestParam code: String): TradingTrendResponse =
        TradingTrendResponse.of(trends.trend(SymbolDto(market, code).toSymbol()))
}
