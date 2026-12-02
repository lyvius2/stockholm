package banghak.stock.engine.adapter.`in`.web.knowledge

import banghak.stock.core.domain.error.NotFoundException
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.market.FinancialStatements
import banghak.stock.core.domain.market.FinancialYear
import banghak.stock.core.domain.market.StockFinancials
import banghak.stock.core.usecase.BrowseFinancialsUseCase
import banghak.stock.engine.adapter.`in`.web.common.MoneyDto
import banghak.stock.engine.adapter.`in`.web.common.SymbolDto
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Instant
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class FinancialYearDto(
    val year: Int,
    val revenue: MoneyDto?,
    val revenueGrowth: String?,
    val grossProfit: MoneyDto?,
    val operatingIncome: MoneyDto?,
    val operatingMargin: String?,
    val netIncome: MoneyDto?,
    val earningsPerShare: MoneyDto?,
    val debtRatio: String?,
    val returnOnEquity: String?,
) {
    companion object {
        fun of(year: FinancialYear, statements: FinancialStatements) =
            FinancialYearDto(
                year = year.year,
                revenue = year.revenue?.let(MoneyDto::of),
                revenueGrowth = statements.revenueGrowthOf(year.year)?.ratio?.toPlainString(),
                grossProfit = year.grossProfit?.let(MoneyDto::of),
                operatingIncome = year.operatingIncome?.let(MoneyDto::of),
                operatingMargin = year.operatingMargin?.ratio?.toPlainString(),
                netIncome = year.netIncome?.let(MoneyDto::of),
                earningsPerShare = year.earningsPerShare?.let(MoneyDto::of),
                debtRatio = year.debtRatio?.ratio?.toPlainString(),
                returnOnEquity = year.returnOnEquity?.ratio?.toPlainString(),
            )
    }
}

data class FinancialsResponse(
    val symbol: SymbolDto,
    val basis: String,
    val receiptNo: String,
    val url: String,
    val fetchedAt: Instant,
    val years: List<FinancialYearDto>,
) {
    companion object {
        fun of(financials: StockFinancials) =
            FinancialsResponse(
                symbol = SymbolDto.of(financials.symbol),
                basis = financials.statements.basis.name,
                receiptNo = financials.statements.receiptNo,
                url = KrDisclosure.viewerUrlOf(financials.statements.receiptNo),
                fetchedAt = financials.fetchedAt,
                years =
                    financials.statements.years.map {
                        FinancialYearDto.of(it, financials.statements)
                    },
            )
    }
}

/**
 * 종목의 재무제표(F15).
 * 공용 자료라 로그인한 누구에게나 같은 값을 줌.
 */
@RestController
@RequestMapping("/fundamentals")
@Profile(RuntimeProfiles.ENGINE)
class FinancialsController(private val financials: BrowseFinancialsUseCase) {
    @GetMapping("/financials")
    fun annual(@RequestParam market: String, @RequestParam code: String): FinancialsResponse =
        FinancialsResponse.of(
            financials.annual(SymbolDto(market, code).toSymbol())
                ?: throw NotFoundException("이 종목의 사업보고서 재무제표가 없습니다")
        )
}
