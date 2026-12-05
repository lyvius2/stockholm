package banghak.stock.core.domain.market

import banghak.stock.core.domain.money.Percent
import java.math.BigDecimal
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class ShortInterestSummaryTest {
    private val november = LocalDate.of(2026, 11, 13)
    private val october = LocalDate.of(2026, 10, 30)
    private val float = FreeFloat(LocalDate.of(2026, 9, 23), BigDecimal("23150460000"))

    @Test
    @DisplayName("결제일이 늦은 두 보고로 증감률을 내고, 유동 주식 대비 비율을 소수 넷째 자리로 반올림함")
    fun comparesLatestTwoReports() {
        val summary =
            ShortInterestSummary.of(
                listOf(report(october, "279579505"), report(november, "305326286")),
                float,
            )

        assertThat(summary.latest?.settlementDate).isEqualTo(november)
        assertThat(summary.previousDate).isEqualTo(october)
        assertThat(summary.changeFromPrevious).isEqualTo(Percent.ofRatio("0.0921"))
        assertThat(summary.floatRatio).isEqualTo(Percent.ofRatio("0.0132"))
        assertThat(summary.floatDate).isEqualTo(float.effectiveDate)
    }

    @Test
    @DisplayName("잔고가 줄었으면 증감률이 음수임")
    fun negativeChange() {
        val summary =
            ShortInterestSummary.of(listOf(report(november, "90"), report(october, "100")), null)

        assertThat(summary.changeFromPrevious).isEqualTo(Percent.ofRatio("-0.1"))
    }

    @Test
    @DisplayName("직전 보고가 없거나 그 잔고가 0이면 증감률과 견준 날짜를 비우고, 유동 주식을 모르거나 0이면 비율을 비움")
    fun missingDenominators() {
        val alone = ShortInterestSummary.of(listOf(report(november, "90")), null)
        val fromZero =
            ShortInterestSummary.of(
                listOf(report(november, "90"), report(october, "0")),
                float.copy(shares = BigDecimal.ZERO),
            )

        assertThat(alone.changeFromPrevious).isNull()
        assertThat(alone.previousDate).isNull()
        assertThat(alone.floatRatio).isNull()
        assertThat(fromZero.changeFromPrevious).isNull()
        assertThat(fromZero.previousDate).isNull()
        assertThat(fromZero.floatRatio).isNull()
        assertThat(fromZero.floatDate).isNull()
    }

    @Test
    @DisplayName("보고가 없는 종목은 모든 값이 빈 요약을 냄")
    fun noReports() {
        val summary = ShortInterestSummary.of(emptyList(), float)

        assertThat(summary.latest).isNull()
        assertThat(summary.floatRatio).isNull()
        assertThat(summary.floatDate).isNull()
    }

    private fun report(date: LocalDate, shares: String) =
        ShortInterestReport(date, BigDecimal(shares))
}
