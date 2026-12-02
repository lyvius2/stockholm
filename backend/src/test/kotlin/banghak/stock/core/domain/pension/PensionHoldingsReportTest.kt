package banghak.stock.core.domain.pension

import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class PensionHoldingsReportTest {
    private val june = dataset("q2", LocalDate.of(2026, 6, 30), LocalDate.of(2026, 8, 13))
    private val september = dataset("q3", LocalDate.of(2026, 9, 30), LocalDate.of(2026, 11, 12))

    @Test
    @DisplayName("앞 분기와 견주어 신규 편입·추가 매수·일부 매도·변동 없음을 가르고, 빠진 종목은 전량 매도로 따로 모음")
    fun classifiesAgainstPreviousQuarter() {
        val previous =
            snapshot(
                june,
                holding(1, "APPLE INC", "037833100", "1000"),
                holding(2, "NVIDIA CORP", "67066G104", "400"),
                holding(3, "TESLA INC", "88160R101", "50"),
                holding(4, "SLB LIMITED", "806857108", "200"),
            )
        val current =
            snapshot(
                september,
                holding(2, "APPLE INC", "037833100", "900"),
                holding(1, "NVIDIA CORP", "67066G104", "500"),
                holding(3, "TESLA INC", "88160R101", "50"),
                holding(4, "PALANTIR", "69608A108", "10"),
            )

        val report = PensionHoldingsReport.of(current, previous)

        assertThat(report.previous).isEqualTo(june)
        assertThat(report.rows.map { it.holding.companyName to it.status })
            .containsExactly(
                "NVIDIA CORP" to HoldingStatus.INCREASED,
                "APPLE INC" to HoldingStatus.DECREASED,
                "TESLA INC" to HoldingStatus.UNCHANGED,
                "PALANTIR" to HoldingStatus.NEW,
            )
        assertThat(report.rows.map { it.sharesChange?.toPlainString() })
            .containsExactly("0.250000", "-0.100000", "0.000000", null)
        assertThat(report.soldOut.map { it.holding.companyName to it.status })
            .containsExactly("SLB LIMITED" to HoldingStatus.SOLD_OUT)
    }

    @Test
    @DisplayName("앞 분기가 없거나 주식 수를 모르는 줄(채권 액면)은 견줄 수 없음으로 둠")
    fun unknownWithoutComparableShares() {
        val bond = holding(1, "SOME BOND", "111111111", null)

        val first = PensionHoldingsReport.of(snapshot(september, bond), null)
        val next = PensionHoldingsReport.of(snapshot(september, bond), snapshot(june, bond))

        assertThat(first.previous).isNull()
        assertThat(first.rows.single().status).isEqualTo(HoldingStatus.UNKNOWN)
        assertThat(first.soldOut).isEmpty()
        assertThat(next.rows.single().status).isEqualTo(HoldingStatus.UNKNOWN)
        assertThat(next.rows.single().sharesChange).isNull()
    }

    private fun dataset(id: String, asOf: LocalDate, publishedOn: LocalDate) =
        PensionDataset(PensionSource.EDGAR_13F, id, asOf, publishedOn, "13F-HR")

    private fun snapshot(dataset: PensionDataset, vararg holdings: PensionHolding) =
        PensionHoldingsSnapshot(dataset, holdings.toList(), Instant.parse("2026-11-13T00:00:00Z"))

    private fun holding(rank: Int, name: String, cusip: String, shares: String?) =
        PensionHolding(rank, name, cusip, shares?.let(::BigDecimal), Money.of("1000", Currency.USD))
}
