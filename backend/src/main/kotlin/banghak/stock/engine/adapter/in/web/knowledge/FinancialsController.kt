package banghak.stock.engine.adapter.`in`.web.knowledge

import banghak.stock.core.domain.error.NotFoundException
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.market.DividendPayment
import banghak.stock.core.domain.market.FinancialStatements
import banghak.stock.core.domain.market.FinancialYear
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.StockDividends
import banghak.stock.core.domain.market.StockFinancials
import banghak.stock.core.usecase.BrowseDividendsUseCase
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
                url = financials.sourceUrl,
                fetchedAt = financials.fetchedAt,
                years =
                    financials.statements.years.map {
                        FinancialYearDto.of(it, financials.statements)
                    },
            )
    }
}

data class DividendPaymentDto(
    val recordDate: String,
    val exDate: String?,
    val payableOn: String?,
    val perShare: MoneyDto,
    val kind: String,
    val trailingYield: String?,
    val url: String?,
) {
    companion object {
        fun of(payment: DividendPayment, market: Market) =
            DividendPaymentDto(
                recordDate = payment.recordDate.toString(),
                exDate = payment.exDate?.toString(),
                payableOn = payment.payableOn?.toString(),
                perShare =
                    MoneyDto(
                        payment.perShare.amount.toPlainString(),
                        payment.perShare.currency.name,
                    ),
                kind = payment.kind.name,
                trailingYield = payment.trailingYield?.ratio?.toPlainString(),
                // 국내 배당은 결정 공시의 원문으로 이어지고, 미국 배당 자료에는 원문이 없음
                url =
                    if (market == Market.KR) KrDisclosure.viewerUrlOf(payment.receiptNo) else null,
            )
    }
}

data class DividendYieldPointDto(val day: String, val trailingYield: String)

data class DividendsResponse(
    val symbol: SymbolDto,
    val checkedAt: Instant,
    val paymentsPerYear: Int?,
    val recordMonths: List<Int>,
    val latest: DividendPaymentDto?,
    val averageAnnualYield: String?,
    val yieldTrend: List<DividendYieldPointDto>,
    val upcoming: DividendPaymentDto?,
    val payments: List<DividendPaymentDto>,
) {
    companion object {
        fun of(dividends: StockDividends): DividendsResponse {
            val history = dividends.history
            val market = dividends.symbol.market
            return DividendsResponse(
                symbol = SymbolDto.of(dividends.symbol),
                checkedAt = dividends.checkedAt,
                paymentsPerYear = history.paymentsPerYear,
                recordMonths = history.recordMonths,
                latest = history.latest?.let { DividendPaymentDto.of(it, market) },
                averageAnnualYield = history.averageAnnualYield?.ratio?.toPlainString(),
                yieldTrend =
                    history.yieldTrend.map {
                        DividendYieldPointDto(
                            it.day.toString(),
                            it.trailingYield.ratio.toPlainString(),
                        )
                    },
                upcoming = history.upcoming?.let { DividendPaymentDto.of(it, market) },
                payments = history.payments.map { DividendPaymentDto.of(it, market) },
            )
        }
    }
}

/**
 * 종목의 재무제표와 배당(F15).
 * 공용 자료라 로그인한 누구에게나 같은 값을 줌.
 */
@RestController
@RequestMapping("/fundamentals")
@Profile(RuntimeProfiles.ENGINE)
class FinancialsController(
    private val financials: BrowseFinancialsUseCase,
    private val dividends: BrowseDividendsUseCase,
) {
    @GetMapping("/dividends")
    fun dividends(@RequestParam market: String, @RequestParam code: String): DividendsResponse =
        DividendsResponse.of(
            dividends.history(SymbolDto(market, code).toSymbol())
                ?: throw NotFoundException("이 종목의 배당 공시를 찾을 수 없습니다")
        )

    @GetMapping("/financials")
    fun annual(@RequestParam market: String, @RequestParam code: String): FinancialsResponse =
        FinancialsResponse.of(
            financials.annual(SymbolDto(market, code).toSymbol())
                ?: throw NotFoundException("이 종목의 사업보고서 재무제표가 없습니다")
        )
}
