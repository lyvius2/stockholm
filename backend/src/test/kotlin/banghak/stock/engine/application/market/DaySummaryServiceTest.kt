package banghak.stock.engine.application.market

import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.trading.Candle
import banghak.stock.core.domain.trading.CandleInterval
import banghak.stock.core.domain.trading.Quantity
import banghak.stock.core.domain.trading.Quote
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.domain.trading.TradingFixtures.krw
import banghak.stock.support.MutableClock
import banghak.stock.support.fakes.FakeMarketData
import banghak.stock.support.fakes.MemoryCandleStore
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class DaySummaryServiceTest {
    // 한국 시간 2026-12-01 10:00
    private val clock = MutableClock(Instant.parse("2026-12-01T01:00:00Z"))
    private val samsung = TradingFixtures.samsung
    private val marketData = FakeMarketData()
    private val service = DaySummaryService(CandleHistory(marketData, MemoryCandleStore(), clock))

    @Test
    @DisplayName("최근 일봉 두 개로 요약을 만들고, 1분 안에 다시 물으면 증권사를 다시 부르지 않음")
    fun summarizesAndReusesForAMinute() {
        daily("2026-11-30", "194000")
        daily("2026-12-01", "192000")

        val summary = service.summary(samsung)
        clock.advance(Duration.ofSeconds(59))
        service.summary(samsung)

        assertThat(summary.close).isEqualTo(krw("192000"))
        assertThat(summary.previousClose).isEqualTo(krw("194000"))
        assertThat(marketData.candleReads).isEqualTo(1)

        clock.advance(Duration.ofSeconds(2))
        service.summary(samsung)
        assertThat(marketData.candleReads).isEqualTo(2)
    }

    @Test
    @DisplayName("요약을 읽은 적이 없는 종목의 현재가는 등락이 없고, 읽은 뒤에는 증권사를 부르지 않고 등락을 계산함")
    fun changeUsesRememberedSummaryOnly() {
        daily("2026-11-30", "194000")
        daily("2026-12-01", "192000")
        val quote = Quote(samsung, krw("193000"), clock.instant())

        assertThat(service.changeOf(quote)).isNull()
        assertThat(marketData.candleReads).isZero()

        service.summary(samsung)
        assertThat(service.changeOf(quote)?.amount).isEqualTo(krw("-1000"))
        assertThat(marketData.candleReads).isEqualTo(1)
    }

    @Test
    @DisplayName("일봉이 하나도 없으면 시세를 받지 못한 것으로 알림")
    fun failsWithoutCandles() {
        assertThatThrownBy { service.summary(samsung) }
            .isInstanceOf(MarketDataUnavailableException::class.java)
    }

    private fun daily(day: String, close: String) {
        val price = krw(close)
        marketData.candles +=
            Candle(
                samsung,
                CandleInterval.DAY_1,
                OffsetDateTime.parse("${day}T00:00:00+09:00").toInstant(),
                price,
                price,
                price,
                price,
                Quantity.of(1),
            )
    }
}
