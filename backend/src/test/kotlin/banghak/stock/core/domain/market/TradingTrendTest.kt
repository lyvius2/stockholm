package banghak.stock.core.domain.market

import banghak.stock.core.domain.money.Percent
import java.math.BigDecimal
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class TradingTrendTest {
    private val lastDay = LocalDate.of(2026, 12, 4)

    @Test
    @DisplayName("확정 기록이 정확히 5일이면 5일 합을 내고 20일 합은 비우며, 4일이면 5일 합도 비움")
    fun windowSumNeedsEnoughConfirmedDays() {
        val five = TradingTrend(confirmedDays(5)).summary()
        val four = TradingTrend(confirmedDays(4)).summary()

        assertThat(sumOf(five, InvestorGroup.FOREIGNER).shortWindow).isEqualByComparingTo("50")
        assertThat(sumOf(five, InvestorGroup.FOREIGNER).longWindow).isNull()
        assertThat(sumOf(four, InvestorGroup.FOREIGNER).shortWindow).isNull()
    }

    @Test
    @DisplayName("확정 기록이 정확히 20일이면 20일 합을 내고, 더 오래된 기록은 합에 넣지 않음")
    fun longWindowUsesLatestTwentyDays() {
        val twenty = TradingTrend(confirmedDays(20)).summary()
        val more = TradingTrend(confirmedDays(23)).summary()

        assertThat(sumOf(twenty, InvestorGroup.INDIVIDUAL).longWindow).isEqualByComparingTo("-200")
        assertThat(sumOf(more, InvestorGroup.INDIVIDUAL).longWindow).isEqualByComparingTo("-200")
        assertThat(sumOf(more, InvestorGroup.INSTITUTION).shortWindow).isEqualByComparingTo("5")
    }

    @Test
    @DisplayName("장중 잠정 기록은 최근 값으로만 보이고 합에는 넣지 않으며, 개인의 최근 값은 비어 있음")
    fun provisionalDayIsExcludedFromSums() {
        val today =
            TradingTrendDay(
                lastDay.plusDays(3),
                mapOf(
                    InvestorGroup.FOREIGNER to BigDecimal("999"),
                    InvestorGroup.INSTITUTION to BigDecimal("-999"),
                ),
            )

        val summary = TradingTrend(confirmedDays(5) + today).summary()

        assertThat(summary.latestDate).isEqualTo(today.date)
        assertThat(summary.isLatestProvisional).isTrue()
        assertThat(sumOf(summary, InvestorGroup.FOREIGNER).latest).isEqualByComparingTo("999")
        assertThat(sumOf(summary, InvestorGroup.INDIVIDUAL).latest).isNull()
        assertThat(sumOf(summary, InvestorGroup.FOREIGNER).shortWindow).isEqualByComparingTo("50")
    }

    @Test
    @DisplayName("항목마다 값이 있는 가장 최근 날을 기준일로 삼음")
    fun eachMetricKeepsItsOwnDate() {
        val days =
            listOf(
                TradingTrendDay(lastDay, programNetBuy = BigDecimal("-30")),
                TradingTrendDay(
                    lastDay.minusDays(1),
                    foreignHoldingRate = Percent.ofRatio("0.5089"),
                    shortSellingRate = Percent.ofRatio("0.02224"),
                    programNetBuy = BigDecimal("70"),
                ),
            )

        val summary = TradingTrend(days).summary()

        assertThat(summary.program).isEqualTo(Dated(lastDay, BigDecimal("-30")))
        assertThat(summary.foreignHolding)
            .isEqualTo(Dated(lastDay.minusDays(1), Percent.ofRatio("0.5089")))
        assertThat(summary.shortSelling?.date).isEqualTo(lastDay.minusDays(1))
        assertThat(summary.marginLoan).isNull()
        assertThat(summary.isLatestProvisional).isTrue()
    }

    @Test
    @DisplayName("신용 잔고 증감률은 5거래일 전 잔고와 견주고, 견줄 기록이 없거나 그 잔고가 0이면 비움")
    fun marginChangeComparesWithFiveDaysEarlier() {
        val balances = listOf("1100", "1", "1", "1", "1", "1000")
        fun daysOf(values: List<String>) = values.mapIndexed { index, balance ->
            TradingTrendDay(
                lastDay.minusDays(index.toLong()),
                marginBalance = BigDecimal(balance),
                marginBalanceRate = Percent.ofRatio("0.0027"),
            )
        }

        val grown = TradingTrend(daysOf(balances)).summary().marginLoan
        val short = TradingTrend(daysOf(balances.take(5))).summary().marginLoan
        val fromZero = TradingTrend(daysOf(balances.take(5) + "0")).summary().marginLoan

        assertThat(grown?.balance).isEqualByComparingTo("1100")
        assertThat(grown?.changeOverShortWindow).isEqualTo(Percent.ofRatio("0.1"))
        assertThat(grown?.date).isEqualTo(lastDay)
        assertThat(short?.changeOverShortWindow).isNull()
        assertThat(fromZero?.changeOverShortWindow).isNull()
    }

    @Test
    @DisplayName("기록이 없으면 날짜와 값이 모두 빈 요약을 냄")
    fun emptyTrend() {
        val summary = TradingTrend(emptyList()).summary()

        assertThat(summary.latestDate).isNull()
        assertThat(summary.isLatestProvisional).isFalse()
        assertThat(summary.netBuys.map { it.investor })
            .containsExactlyElementsOf(InvestorGroup.entries)
        assertThat(summary.netBuys).allMatch { it.latest == null && it.shortWindow == null }
    }

    private fun sumOf(summary: TradingTrendSummary, investor: InvestorGroup) =
        summary.netBuys.single { it.investor == investor }

    // 하루에 개인 -10, 외국인 +10, 기관 +1
    private fun confirmedDays(count: Int) =
        (0 until count).map { index ->
            TradingTrendDay(
                lastDay.minusDays(index.toLong()),
                mapOf(
                    InvestorGroup.INDIVIDUAL to BigDecimal("-10"),
                    InvestorGroup.FOREIGNER to BigDecimal("10"),
                    InvestorGroup.INSTITUTION to BigDecimal("1"),
                ),
            )
        }
}
