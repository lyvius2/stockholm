package banghak.stock.core.domain.market

import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.money.Percent
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class FinancialsTest {
    private val latest = year(2025, revenue = "1000", operatingIncome = "150", netIncome = "120")
    private val previous = year(2024, revenue = "800", operatingIncome = "80", netIncome = "60")

    @Test
    @DisplayName("영업이익률·부채비율·ROE는 각각 매출액·자본총계·기말 자본총계로 나눈 비율임")
    fun ratios() {
        assertThat(latest.operatingMargin).isEqualTo(Percent.ofRatio("0.15"))
        assertThat(latest.debtRatio).isEqualTo(Percent.ofRatio("0.5"))
        assertThat(latest.returnOnEquity).isEqualTo(Percent.ofRatio("0.3"))
    }

    @Test
    @DisplayName("나눌 값을 모르거나 0이면 비율을 계산하지 않음: 금융업은 매출액이 없어 영업이익률이 없음")
    fun ratiosNeedBothValues() {
        val financial = latest.copy(revenue = null)
        val noEquity = latest.copy(equity = krw("0"))

        assertThat(financial.operatingMargin).isNull()
        assertThat(financial.returnOnEquity).isNotNull()
        assertThat(noEquity.debtRatio).isNull()
        assertThat(noEquity.returnOnEquity).isNull()
    }

    @Test
    @DisplayName("매출 증가율은 전년 매출액 대비이며, 전년이 없는 가장 오래된 연도나 매출액을 모르는 연도는 없음")
    fun revenueGrowth() {
        val statements =
            FinancialStatements(
                StatementBasis.CONSOLIDATED,
                "20260311000001",
                listOf(latest, previous),
            )

        assertThat(statements.revenueGrowthOf(2025)).isEqualTo(Percent.ofRatio("0.25"))
        assertThat(statements.revenueGrowthOf(2024)).isNull()
        assertThat(
                statements
                    .copy(years = listOf(latest, previous.copy(revenue = null)))
                    .revenueGrowthOf(2025)
            )
            .isNull()
    }

    private fun year(year: Int, revenue: String, operatingIncome: String, netIncome: String) =
        FinancialYear(
            year = year,
            revenue = krw(revenue),
            grossProfit = null,
            operatingIncome = krw(operatingIncome),
            netIncome = krw(netIncome),
            assets = krw("600"),
            liabilities = krw("200"),
            equity = krw("400"),
            earningsPerShare = krw("10"),
        )

    private fun krw(amount: String) = Money.of(amount, Currency.KRW)
}
