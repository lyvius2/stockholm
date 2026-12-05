package banghak.stock.engine.application.market

import banghak.stock.core.domain.error.BrokerAccessDeniedException
import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.market.InvestorGroup
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.market.TradingTrendDay
import banghak.stock.core.domain.market.TradingTrendView
import banghak.stock.core.port.TradingTrendPort
import banghak.stock.support.MutableClock
import banghak.stock.support.fakes.MemoryTradingTrendStore
import banghak.stock.support.fakes.StubTradingTrendSource
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class TradingTrendServiceTest {
    private val clock = MutableClock(Instant.parse("2026-12-07T01:00:00Z"))
    private val samsung = Symbol(Market.KR, "005930")
    private val hynix = Symbol(Market.KR, "000660")
    private val source = StubTradingTrendSource()
    private val store = MemoryTradingTrendStore()
    private val service = TradingTrendService(source, store, clock)

    @Test
    @DisplayName("받은 기록을 저장하고 그 기록으로 요약을 만들며, 10분 안에 같은 종목을 다시 물으면 출처를 부르지 않음")
    fun fetchesStoresAndReusesWithinInterval() {
        source.days = listOf(day("2026-12-04", foreigner = "10"))

        val first = service.trend(samsung)
        clock.advance(Duration.ofMinutes(10).minusSeconds(1))
        service.trend(samsung)
        service.trend(hynix)

        assertThat(first.isDelayed).isFalse()
        assertThat(first.summary.latestDate).isEqualTo(LocalDate.of(2026, 12, 4))
        assertThat(store.recent(samsung, 10)).hasSize(1)
        assertThat(source.requested).containsExactly(samsung, hynix)
    }

    @Test
    @DisplayName("정확히 10분이 지나면 다시 받고, 같은 날짜의 기록은 새 값으로 바뀜")
    fun refetchesAfterInterval() {
        source.days = listOf(day("2026-12-07", foreigner = "10"))
        service.trend(samsung)
        source.days = listOf(day("2026-12-07", foreigner = "25"))
        clock.advance(Duration.ofMinutes(10))

        val view = service.trend(samsung)

        assertThat(source.requested).hasSize(2)
        assertThat(latestOf(view.summary.netBuys, InvestorGroup.FOREIGNER))
            .isEqualByComparingTo("25")
    }

    @Test
    @DisplayName("새로 받지 못하면 저장해 둔 기록으로 요약을 만들어 지연으로 표시하고, 1분 뒤에 다시 시도함")
    fun fallsBackToStoredDays() {
        source.days = listOf(day("2026-12-04", foreigner = "10"))
        service.trend(samsung)
        clock.advance(Duration.ofMinutes(10))
        source.failure = MarketDataUnavailableException("토스가 오류를 돌려주었습니다")

        val delayed = service.trend(samsung)
        clock.advance(Duration.ofSeconds(59))
        val stillDelayed = service.trend(samsung)
        assertThat(source.requested).hasSize(2)
        assertThat(stillDelayed.isDelayed).isTrue()
        clock.advance(Duration.ofSeconds(1))
        source.failure = null
        val recovered = service.trend(samsung)

        assertThat(delayed.isDelayed).isTrue()
        assertThat(delayed.summary.latestDate).isEqualTo(LocalDate.of(2026, 12, 4))
        assertThat(recovered.isDelayed).isFalse()
        assertThat(source.requested).hasSize(3)
    }

    @Test
    @DisplayName("같은 종목을 동시에 물어도 출처는 한 번만 부르고, 기다린 요청도 같은 결과를 받음")
    fun concurrentRequestsShareOneFetch() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val calls = AtomicInteger()
        val slowSource = TradingTrendPort { _, _ ->
            calls.incrementAndGet()
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            listOf(day("2026-12-04", foreigner = "10"))
        }
        val slowService = TradingTrendService(slowSource, store, clock)

        Executors.newVirtualThreadPerTaskExecutor().use { executor ->
            val first = executor.submit<TradingTrendView> { slowService.trend(samsung) }
            entered.await(5, TimeUnit.SECONDS)
            val second = executor.submit<TradingTrendView> { slowService.trend(samsung) }
            // 둘째 요청이 잠금에서 기다리는 동안 다른 종목은 막히지 않음
            assertThat(service.trend(hynix).isDelayed).isFalse()
            release.countDown()

            assertThat(first.get(5, TimeUnit.SECONDS).isDelayed).isFalse()
            assertThat(second.get(5, TimeUnit.SECONDS).summary.latestDate)
                .isEqualTo(LocalDate.of(2026, 12, 4))
        }
        assertThat(calls.get()).isEqualTo(1)
    }

    @Test
    @DisplayName("국내 종목이 아니면 출처를 부르지 않고 거부하며, 접속 거부는 삼키지 않고 올림")
    fun rejectsForeignSymbolAndKeepsAccessDenial() {
        assertThatThrownBy { service.trend(Symbol(Market.US, "NVDA")) }
            .isInstanceOf(InvalidValueException::class.java)
        assertThat(source.requested).isEmpty()

        source.failure = BrokerAccessDeniedException("토스가 접속을 거부했습니다")
        assertThatThrownBy { service.trend(samsung) }
            .isInstanceOf(BrokerAccessDeniedException::class.java)
    }

    private fun latestOf(
        sums: List<banghak.stock.core.domain.market.NetBuySum>,
        investor: InvestorGroup,
    ): BigDecimal? = sums.single { it.investor == investor }.latest

    private fun day(date: String, foreigner: String) =
        TradingTrendDay(
            LocalDate.parse(date),
            mapOf(InvestorGroup.FOREIGNER to BigDecimal(foreigner)),
        )
}
