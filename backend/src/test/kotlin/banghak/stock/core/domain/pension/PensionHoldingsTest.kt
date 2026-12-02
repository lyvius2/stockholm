package banghak.stock.core.domain.pension

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class PensionHoldingsTest {
    private val quarterEnd = LocalDate.of(2026, 9, 30)
    private val dataset =
        PensionDataset(
            PensionSource.EDGAR_13F,
            "0001193125-26-456954",
            quarterEnd,
            LocalDate.of(2026, 11, 12),
            "13F-HR",
        )
    private val apple = holding(1, "APPLE INC", "037833100", "1000", "250000")
    private val nvidia = holding(2, "NVIDIA CORP", "67066G104", "500", "90000")
    private val slb = holding(3, "SLB LIMITED", "806857108", "200", "9000")

    @Test
    @DisplayName("내용 해시는 줄의 순서와 순위에 상관없고, 주식 수나 평가액이 바뀌면 달라짐")
    fun contentHash() {
        val base = snapshot(apple, nvidia)

        assertThat(snapshot(nvidia.copy(rank = 1), apple.copy(rank = 2)).contentHash)
            .isEqualTo(base.contentHash)
        assertThat(snapshot(apple.copy(shares = BigDecimal("1000.00")), nvidia).contentHash)
            .isEqualTo(base.contentHash)
        assertThat(snapshot(apple.copy(shares = BigDecimal("1001")), nvidia).contentHash)
            .isNotEqualTo(base.contentHash)
        assertThat(snapshot(apple, nvidia.copy(valuation = usd("90001"))).contentHash)
            .isNotEqualTo(base.contentHash)
    }

    @Test
    @DisplayName("차이는 새로 편입된 종목·전량 빠진 종목·주식 수 변동이 큰 종목과 총 평가액을 알려 줌")
    fun diffBetweenQuarters() {
        val previous = snapshot(apple, nvidia)
        val next =
            snapshot(
                apple.copy(shares = BigDecimal("1250"), valuation = usd("300000")),
                slb.copy(rank = 2),
            )

        val diff = PensionHoldingsDiff.between(previous, next)

        assertThat(diff.added.map { it.companyName }).containsExactly("SLB LIMITED")
        assertThat(diff.removed.map { it.companyName }).containsExactly("NVIDIA CORP")
        assertThat(diff.topMovers.single().sharesChange).isEqualByComparingTo("0.25")
        assertThat(diff.totalBefore).isEqualTo(usd("340000"))
        assertThat(diff.totalAfter).isEqualTo(usd("309000"))
    }

    @Test
    @DisplayName("주식 수가 그대로인 종목은 변동 목록에 없고, 변동 목록은 큰 순으로 열 건까지만 실음")
    fun moversAreRankedAndCapped() {
        val before = (1..15).map { holding(it, "CORP $it", "CUSIP%04d".format(it), "100", "1000") }
        val after =
            before.map { it.copy(shares = BigDecimal(100 + it.rank)) } +
                holding(16, "SAME", "SAME00001", "5", "10")
        val previous =
            snapshot(*(before + holding(16, "SAME", "SAME00001", "5", "10")).toTypedArray())

        val movers =
            PensionHoldingsDiff.between(previous, snapshot(*after.toTypedArray())).topMovers

        assertThat(movers).hasSize(PensionHoldingsDiff.TOP_MOVERS)
        assertThat(movers.first().after.companyName).isEqualTo("CORP 15")
        assertThat(movers.map { it.after.companyName }).doesNotContain("SAME")
    }

    @Test
    @DisplayName("CUSIP이 없으면 정리한 회사 이름으로 맞추고, 식별자가 비거나 공개일이 기준일보다 앞선 자료는 만들 수 없음")
    fun keysAndValidation() {
        assertThat(holding(1, "Apple Inc.", null, null, "1").key).isEqualTo("APPLEINC")
        assertThat(apple.key).isEqualTo("037833100")
        assertThatThrownBy { dataset.copy(datasetId = " ") }
            .isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy { dataset.copy(publishedOn = quarterEnd.minusDays(1)) }
            .isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy { apple.copy(rank = 0) }.isInstanceOf(InvalidValueException::class.java)
    }

    private fun snapshot(vararg holdings: PensionHolding) =
        PensionHoldingsSnapshot(dataset, holdings.toList(), Instant.parse("2026-11-13T00:00:00Z"))

    private fun holding(rank: Int, name: String, cusip: String?, shares: String?, value: String) =
        PensionHolding(rank, name, cusip, shares?.let(::BigDecimal), usd(value))

    private fun usd(amount: String) = Money.of(amount, Currency.USD)
}
