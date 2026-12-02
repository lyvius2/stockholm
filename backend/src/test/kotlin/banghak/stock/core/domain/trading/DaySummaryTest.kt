package banghak.stock.core.domain.trading

import banghak.stock.core.domain.money.Percent
import banghak.stock.core.domain.trading.TradingFixtures.krw
import banghak.stock.core.domain.trading.TradingFixtures.usd
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class DaySummaryTest {
    private val samsung = TradingFixtures.samsung
    private val monday = daily("2026-11-30", open = "190000", close = "194000")
    private val tuesday = daily("2026-12-01", open = "193000", close = "192000")
    private val summary = requireNotNull(DaySummary.of(samsung, listOf(tuesday, monday), false))

    @Test
    @DisplayName("가장 최근 일봉이 그날의 값이 되고 그 앞 일봉의 종가가 전일 종가이며, 등락은 금액과 비율로 나옴")
    fun latestCandleAndPreviousClose() {
        assertThat(summary.tradingDay).isEqualTo(LocalDate.of(2026, 12, 1))
        assertThat(summary.open).isEqualTo(krw("193000"))
        assertThat(summary.previousClose).isEqualTo(krw("194000"))
        assertThat(summary.change)
            .isEqualTo(PriceChange(krw("-2000"), Percent.ofRatio("-0.010309")))
    }

    @Test
    @DisplayName("일봉이 하나뿐이면 전일 종가와 등락이 없고, 하나도 없으면 요약을 만들지 않음")
    fun singleOrNoCandle() {
        val listedToday = requireNotNull(DaySummary.of(samsung, listOf(tuesday), true))

        assertThat(listedToday.previousClose).isNull()
        assertThat(listedToday.change).isNull()
        assertThat(listedToday.isDelayed).isTrue()
        assertThat(DaySummary.of(samsung, emptyList(), false)).isNull()
    }

    @Test
    @DisplayName("같은 거래일의 체결은 전일 종가를, 다음 날의 체결(오늘 일봉이 아직 없는 장 초반)은 그 일봉의 종가를 기준으로 등락을 계산함")
    fun changeBaseFollowsTradeDate() {
        val sameDay = kst("2026-12-01T10:00:00")
        val nextMorning = kst("2026-12-02T08:05:00")

        assertThat(summary.changeOf(krw("195000"), sameDay)?.amount).isEqualTo(krw("1000"))
        assertThat(summary.changeOf(krw("195000"), nextMorning)?.amount).isEqualTo(krw("3000"))
        // 정확히 자정은 다음 날임
        assertThat(summary.changeOf(krw("192000"), kst("2026-12-02T00:00:00"))?.amount)
            .isEqualTo(krw("0"))
        assertThat(summary.changeOf(krw("192000"), kst("2026-12-01T23:59:59"))?.amount)
            .isEqualTo(krw("-2000"))
    }

    @Test
    @DisplayName("통화가 다른 가격이나 기준 종가가 없는 경우에는 등락을 계산하지 않음")
    fun noChangeWithoutComparableBase() {
        val listedToday = requireNotNull(DaySummary.of(samsung, listOf(tuesday), false))

        assertThat(summary.changeOf(usd("100.00"), kst("2026-12-01T10:00:00"))).isNull()
        assertThat(listedToday.changeOf(krw("195000"), kst("2026-12-01T10:00:00"))).isNull()
    }

    private fun daily(day: String, open: String, close: String) =
        Candle(
            samsung,
            CandleInterval.DAY_1,
            kst("${day}T00:00:00"),
            krw(open),
            krw(open),
            krw(close),
            krw(close),
            Quantity.of(1000),
        )

    private fun kst(text: String): Instant = OffsetDateTime.parse("$text+09:00").toInstant()
}
