package banghak.stock.core.domain.market

import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.money.Percent
import java.math.BigDecimal
import java.time.LocalDate
import java.util.TreeMap
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class DividendLedgerTest {
    private val today = LocalDate.of(2026, 12, 3)
    private val closes = TreeMap<LocalDate, BigDecimal>()
    private var receiptSeq = 0

    @Test
    @DisplayName("12개월 합은 배당기준일이 정확히 1년 전인 배당을 넣지 않고, 하루 뒤인 배당은 넣음")
    fun trailingSumExcludesExactlyOneYearAgo() {
        closes[LocalDate.of(2026, 6, 30)] = BigDecimal("10000")
        val exactlyOneYearAgo = decision(LocalDate.of(2025, 6, 30), "300")
        val dayAfter = decision(LocalDate.of(2025, 7, 1), "200")
        val current = decision(LocalDate.of(2026, 6, 30), "100")

        val history = ledgerOf(exactlyOneYearAgo, dayAfter, current).historyAsOf(today)

        // (200 + 100) ÷ 10000
        assertThat(history.payments.first().trailingYield).isEqualTo(Percent.ofRatio("0.03"))
    }

    @Test
    @DisplayName("배당기준일이 휴장이면 직전 거래일 종가로 나누고, 열흘 넘게 종가가 없으면 수익률을 모르는 것으로 둠")
    fun usesPreviousTradingDayClose() {
        closes[LocalDate.of(2025, 12, 30)] = BigDecimal("50000")
        closes[LocalDate.of(2024, 12, 20)] = BigDecimal("40000")
        val history =
            ledgerOf(
                    decision(LocalDate.of(2025, 12, 31), "1000"),
                    decision(LocalDate.of(2024, 12, 31), "1000"),
                )
                .historyAsOf(today)

        assertThat(history.payments.map { it.trailingYield })
            .containsExactly(Percent.ofRatio("0.02"), null)
    }

    @Test
    @DisplayName("주기는 최근 24개월 횟수로 정함: 여덟 번은 분기, 네 번은 반기, 두 번은 연 1회이고 특별배당 한 번이 섞여도 바뀌지 않음")
    fun infersFrequency() {
        val quarterly =
            listOf("2025-03-31", "2025-06-30", "2025-09-30", "2025-12-31")
                .flatMap {
                    listOf(it, it.replace("2025", "2026").replace("2026-12-31", "2024-12-31"))
                }
                .map { decision(LocalDate.parse(it), "100", DividendKind.QUARTERLY) }
        val yearly =
            listOf(
                decision(LocalDate.of(2024, 12, 31), "500"),
                decision(LocalDate.of(2025, 12, 31), "500"),
            )
        val special = decision(LocalDate.of(2026, 6, 30), "50", DividendKind.INTERIM)

        val quarterlyHistory = ledgerOf(*quarterly.toTypedArray()).historyAsOf(today)
        assertThat(quarterlyHistory.paymentsPerYear).isEqualTo(4)
        assertThat(quarterlyHistory.recordMonths).containsExactly(3, 6, 9, 12)
        assertThat(ledgerOf(*quarterly.take(4).toTypedArray()).historyAsOf(today).paymentsPerYear)
            .isEqualTo(2)
        assertThat(ledgerOf(*yearly.toTypedArray()).historyAsOf(today).paymentsPerYear).isEqualTo(1)
        assertThat(ledgerOf(*(yearly + special).toTypedArray()).historyAsOf(today).paymentsPerYear)
            .isEqualTo(1)
        assertThat(ledgerOf().historyAsOf(today).paymentsPerYear).isNull()
    }

    @Test
    @DisplayName("주기는 정확히 24개월 전의 배당을 세지 않음")
    fun frequencyWindowExcludesExactlyTwoYearsAgo() {
        val history =
            ledgerOf(decision(today.minusYears(2), "500"), decision(today.minusYears(1), "500"))
                .historyAsOf(today)

        assertThat(history.recordMonths).containsExactly(12)
        assertThat(history.payments).hasSize(2)
    }

    @Test
    @DisplayName("평균 연 수익률은 최근 다섯 해의 그해 배당 합 ÷ 그해 마지막 종가의 평균이고, 배당이 시작되기 전 해와 종가가 없는 해는 뺌")
    fun averagesAnnualYield() {
        closes[LocalDate.of(2023, 12, 28)] = BigDecimal("10000")
        closes[LocalDate.of(2024, 12, 30)] = BigDecimal("20000")
        closes[LocalDate.of(2025, 12, 30)] = BigDecimal("10000")
        val history =
            ledgerOf(
                    decision(LocalDate.of(2022, 12, 31), "900"),
                    decision(LocalDate.of(2023, 6, 30), "100", DividendKind.INTERIM),
                    decision(LocalDate.of(2023, 12, 31), "200"),
                    decision(LocalDate.of(2024, 12, 31), "200"),
                    decision(LocalDate.of(2025, 12, 31), "500"),
                )
                .historyAsOf(today)

        // 2022년은 종가가 없어 빠짐: (0.03 + 0.01 + 0.05) ÷ 3
        assertThat(history.averageAnnualYield).isEqualTo(Percent.ofRatio("0.03"))
    }

    @Test
    @DisplayName("3월까지는 지난해 결산배당이 아직 공시되지 않았을 수 있어 평균에 지난해를 넣지 않고, 4월부터 넣음")
    fun lastYearCountsFromApril() {
        closes[LocalDate.of(2024, 12, 30)] = BigDecimal("10000")
        closes[LocalDate.of(2025, 12, 30)] = BigDecimal("10000")
        val ledger =
            ledgerOf(
                decision(LocalDate.of(2024, 12, 31), "100"),
                decision(LocalDate.of(2025, 12, 31), "300"),
            )

        assertThat(ledger.historyAsOf(LocalDate.of(2026, 3, 31)).averageAnnualYield)
            .isEqualTo(Percent.ofRatio("0.01"))
        assertThat(ledger.historyAsOf(LocalDate.of(2026, 4, 1)).averageAnnualYield)
            .isEqualTo(Percent.ofRatio("0.02"))
    }

    @Test
    @DisplayName("수익률 추이는 최근 52주를 주 단위로 오래된 날부터 주고, 종가가 없는 주는 뺌")
    fun weeklyYieldTrend() {
        closes[today] = BigDecimal("20000")
        closes[today.minusWeeks(1)] = BigDecimal("10000")
        closes[today.minusWeeks(52)] = BigDecimal("10000")
        val history = ledgerOf(decision(today.minusMonths(2), "400")).historyAsOf(today)

        assertThat(history.yieldTrend)
            .containsExactly(
                DividendYieldPoint(today.minusWeeks(52), Percent.ZERO),
                // 한 주 뒤는 열흘 안의 직전 종가(52주 전)를 쓰고, 그다음 주부터는 종가가 없어 빠짐
                DividendYieldPoint(today.minusWeeks(51), Percent.ZERO),
                DividendYieldPoint(today.minusWeeks(1), Percent.ofRatio("0.04")),
                DividendYieldPoint(today, Percent.ofRatio("0.02")),
            )
    }

    @Test
    @DisplayName("정정 공시가 있으면 같은 배당기준일·구분에서 접수번호가 늦은 것만 쓰고, 배당기준일이나 금액을 읽지 못한 결정은 버림")
    fun correctionReplacesOriginal() {
        val recordDate = LocalDate.of(2025, 12, 31)
        val original = decision(recordDate, "500")
        val corrected = decision(recordDate, "450")
        val unreadable = original.copy(receiptNo = "99999999999999", recordDate = null)
        val noAmount = decision(LocalDate.of(2024, 12, 31), "0")

        val history = ledgerOf(corrected, original, unreadable, noAmount).historyAsOf(today)

        assertThat(history.payments.map { it.perShare }).containsExactly(krw("450"))
        assertThat(history.payments.single().receiptNo).isEqualTo(corrected.receiptNo)
    }

    @Test
    @DisplayName("우선주는 종류주식 배당금으로 계산하고, 종류주식 배당금이 없는 결정은 넣지 않음")
    fun preferredShareUsesItsOwnAmount() {
        val both = decision(LocalDate.of(2025, 12, 31), "500").copy(preferredPerShare = krw("550"))
        val commonOnly = decision(LocalDate.of(2024, 12, 31), "500")

        val history =
            DividendLedger(listOf(both, commonOnly), ShareClass.PREFERRED, closes)
                .historyAsOf(today)

        assertThat(history.payments.map { it.perShare }).containsExactly(krw("550"))
    }

    @Test
    @DisplayName("직전 배당은 배당기준일이 지난 가장 최근 것이고, 다음 배당은 배당기준일이 남았거나 지급을 기다리는 것임")
    fun latestAndUpcoming() {
        val paid =
            decision(LocalDate.of(2026, 6, 30), "100", DividendKind.QUARTERLY)
                .copy(payableOn = LocalDate.of(2026, 8, 20))
        val awaitingPayment =
            decision(LocalDate.of(2026, 9, 30), "100", DividendKind.QUARTERLY)
                .copy(payableOn = today)
        val announced = decision(LocalDate.of(2026, 12, 31), "400")

        val history = ledgerOf(paid, awaitingPayment, announced).historyAsOf(today)
        assertThat(history.latest?.recordDate).isEqualTo(LocalDate.of(2026, 9, 30))
        assertThat(history.upcoming?.recordDate).isEqualTo(LocalDate.of(2026, 9, 30))

        val afterPayment = ledgerOf(paid, awaitingPayment, announced).historyAsOf(today.plusDays(1))
        assertThat(afterPayment.upcoming?.recordDate).isEqualTo(LocalDate.of(2026, 12, 31))
    }

    @Test
    @DisplayName("지급 예정일이 없는 결산배당은 배당기준일부터 넉 달 동안 지급을 기다리는 것으로 보고, 그 뒤에는 다음 배당에서 뺌")
    fun yearEndWithoutPayableDateWaitsFourMonths() {
        val ledger = ledgerOf(decision(LocalDate.of(2025, 12, 31), "400"))

        assertThat(ledger.historyAsOf(LocalDate.of(2026, 4, 30)).upcoming).isNotNull()
        assertThat(ledger.historyAsOf(LocalDate.of(2026, 5, 1)).upcoming).isNull()
    }

    private fun ledgerOf(vararg decisions: DividendDecision) =
        DividendLedger(decisions.toList(), ShareClass.COMMON, closes)

    private fun decision(
        recordDate: LocalDate,
        perShare: String,
        kind: DividendKind = DividendKind.YEAR_END,
    ) =
        DividendDecision(
            receiptNo = "2026010190%04d".format(++receiptSeq),
            receivedOn = recordDate.minusDays(30),
            kind = kind,
            recordDate = recordDate,
            payableOn = null,
            commonPerShare = krw(perShare),
            preferredPerShare = null,
        )

    private fun krw(amount: String) = Money.of(amount, Currency.KRW)
}
