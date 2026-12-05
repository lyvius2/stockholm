package banghak.stock.engine.adapter.out.toss

import banghak.stock.core.domain.market.InvestorGroup
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.market.TradingTrendDay
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.port.TradingTrendPort
import banghak.stock.shared.config.RuntimeProfiles
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import io.github.resilience4j.ratelimiter.annotation.RateLimiter
import java.math.BigDecimal
import java.time.LocalDate
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component

/**
 * 토스 국내 수급 어댑터.
 * 투자자별 매매·공매도·신용·프로그램 네 조회를 날짜로 묶어 하루치 기록으로 만듦.
 * 계좌와 무관한 공용 정보라 admin의 키로 부름.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class TossTradingTrendAdapter(
    private val trends: TossTradingTrendClient,
    private val callers: TossCallerResolver,
) : TradingTrendPort {
    // 네 조회 중 하나라도 실패하면 전체를 실패로 올림.
    // 일부만 채운 기록을 저장하면 받아 둔 값이 빈 값으로 덮임
    @RateLimiter(name = "toss-trading-trend")
    @CircuitBreaker(name = "toss-trading-trend", fallbackMethod = "recentUnavailable")
    override fun recent(symbol: Symbol, days: Int): List<TradingTrendDay> {
        val caller = callers.publicMarketCaller()
        val code = symbol.code
        val investors = recordsOf(trends.investorTrading(caller, code, days)) { it.date }
        val shorts = recordsOf(trends.shortSelling(caller, code, days)) { it.date }
        val credits = recordsOf(trends.creditTrades(caller, code, days)) { it.date }
        val programs = recordsOf(trends.programTrades(caller, code, days)) { it.date }
        return (investors.keys + shorts.keys + credits.keys + programs.keys)
            .sortedDescending()
            .take(days)
            .map { date ->
                TradingTrendDay(
                    date = date,
                    netBuy = netBuyOf(investors[date]),
                    foreignHoldingRate =
                        investors[date]?.foreignerHolding?.holdingRate?.let { Percent(it) },
                    shortSellingRate = shorts[date]?.shortSellingVolumeRate?.let { Percent(it) },
                    marginBalance = credits[date]?.marginLoan?.balanceQuantity,
                    marginBalanceRate = credits[date]?.marginLoan?.balanceRate?.let { Percent(it) },
                    programNetBuy = programs[date]?.let(::programNetBuyOf),
                )
            }
    }

    fun recentUnavailable(symbol: Symbol, days: Int, cause: Throwable): List<TradingTrendDay> =
        TossResponses.marketFallback(cause)

    private fun <T> recordsOf(
        call: retrofit2.Call<TossEnvelope<TossTrendRecords<T>>>,
        dateOf: (T) -> String,
    ): Map<LocalDate, T> =
        TossResponses.marketResultOf(call.execute()).records.associateBy {
            LocalDate.parse(dateOf(it))
        }

    private fun netBuyOf(record: TossInvestorTradingRecord?): Map<InvestorGroup, BigDecimal> {
        if (record == null) return emptyMap()
        return listOf(
                InvestorGroup.INDIVIDUAL to record.individual,
                InvestorGroup.FOREIGNER to record.foreigner,
                InvestorGroup.INSTITUTION to record.institution,
            )
            .mapNotNull { (investor, volume) -> volume?.netBuyVolume?.let { investor to it } }
            .toMap()
    }

    // 차익·비차익 가운데 한쪽만 온 날은 합을 알 수 없어 비움
    private fun programNetBuyOf(record: TossProgramTradeRecord): BigDecimal? {
        val arbitrage = record.arbitrage?.netBuyVolume ?: return null
        val nonArbitrage = record.nonArbitrage?.netBuyVolume ?: return null
        return arbitrage + nonArbitrage
    }
}
