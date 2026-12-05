package banghak.stock.engine.application.market

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.market.FreeFloat
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.ShortInterestReport
import banghak.stock.core.domain.market.ShortInterestView
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.ShortInterestPort
import banghak.stock.support.MutableClock
import java.math.BigDecimal
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class ShortInterestServiceTest {
    private val clock = MutableClock(Instant.parse("2026-12-06T01:00:00Z"))
    private val nvidia = Symbol(Market.US, "NVDA")
    private val november = LocalDate.of(2026, 11, 13)
    private var reportCalls = 0
    private var floatCalls = 0
    private var failure: RuntimeException? = null
    private var beforeAnswer: () -> Unit = {}
    private val source =
        object : ShortInterestPort {
            override fun recentReports(symbol: Symbol, count: Int): List<ShortInterestReport> {
                reportCalls++
                beforeAnswer()
                failure?.let { throw it }
                return listOf(
                        ShortInterestReport(november, BigDecimal("110")),
                        ShortInterestReport(november.minusDays(14), BigDecimal("100")),
                        ShortInterestReport(november.minusDays(28), BigDecimal("1")),
                    )
                    .take(count)
            }

            override fun freeFloat(symbol: Symbol): FreeFloat? {
                floatCalls++
                return FreeFloat(november, BigDecimal("1000"))
            }
        }
    private val service = ShortInterestService(source, clock)

    @Test
    @DisplayName("가장 최근 두 보고와 유동 주식으로 요약을 만들고, 24시간 안에 다시 물으면 출처를 부르지 않음")
    fun fetchesOnceADay() {
        val view = service.shortInterest(nvidia)
        clock.advance(Duration.ofHours(24).minusSeconds(1))
        service.shortInterest(nvidia)

        assertThat(view.isDelayed).isFalse()
        assertThat(view.summary.latest?.shares).isEqualByComparingTo("110")
        assertThat(view.summary.changeFromPrevious?.ratio).isEqualByComparingTo("0.1")
        assertThat(view.summary.floatRatio?.ratio).isEqualByComparingTo("0.11")
        assertThat(reportCalls).isEqualTo(1)
        assertThat(floatCalls).isEqualTo(1)

        clock.advance(Duration.ofSeconds(1))
        service.shortInterest(nvidia)
        assertThat(reportCalls).isEqualTo(2)
    }

    @Test
    @DisplayName("새로 받지 못하면 전에 받은 요약으로 답하며 지연으로 표시하고, 재시도 대기 중에도 지연으로 남음")
    fun keepsKnownSummaryWhenRefreshFails() {
        service.shortInterest(nvidia)
        clock.advance(Duration.ofHours(24))
        failure = MarketDataUnavailableException("Massive 호출 한도를 넘었습니다")

        val delayed = service.shortInterest(nvidia)
        clock.advance(Duration.ofSeconds(59))
        val stillDelayed = service.shortInterest(nvidia)
        assertThat(reportCalls).isEqualTo(2)
        clock.advance(Duration.ofSeconds(1))
        failure = null
        val recovered = service.shortInterest(nvidia)

        assertThat(delayed.isDelayed).isTrue()
        assertThat(delayed.summary.latest?.settlementDate).isEqualTo(november)
        assertThat(stillDelayed.isDelayed).isTrue()
        assertThat(recovered.isDelayed).isFalse()
        assertThat(reportCalls).isEqualTo(3)
    }

    @Test
    @DisplayName("받지 못했고 전에 받은 값도 없으면 시세 없음으로 올리고, 1분 안에는 출처를 다시 부르지 않음")
    fun failsWithoutKnownSummary() {
        failure = MarketDataUnavailableException("Massive에 연결하지 못했습니다")

        assertThatThrownBy { service.shortInterest(nvidia) }
            .isInstanceOf(MarketDataUnavailableException::class.java)
        assertThatThrownBy { service.shortInterest(nvidia) }
            .isInstanceOf(MarketDataUnavailableException::class.java)
        assertThat(reportCalls).isEqualTo(1)
    }

    @Test
    @DisplayName("수집이 1분 넘게 걸린 뒤 실패해도 실패한 때부터 1분 동안은 다시 부르지 않음")
    fun retryWaitStartsWhenFetchEnds() {
        beforeAnswer = { clock.advance(Duration.ofSeconds(61)) }
        failure = MarketDataUnavailableException("Massive 호출 한도를 넘었습니다")

        assertThatThrownBy { service.shortInterest(nvidia) }
            .isInstanceOf(MarketDataUnavailableException::class.java)
        beforeAnswer = {}
        clock.advance(Duration.ofSeconds(59))
        assertThatThrownBy { service.shortInterest(nvidia) }
            .isInstanceOf(MarketDataUnavailableException::class.java)
        assertThat(reportCalls).isEqualTo(1)

        clock.advance(Duration.ofSeconds(1))
        failure = null
        assertThat(service.shortInterest(nvidia).isDelayed).isFalse()
        assertThat(reportCalls).isEqualTo(2)
    }

    @Test
    @DisplayName("미국 종목이 아니면 출처를 부르지 않고 거부하며, 키 없음은 삼키지 않고 올림")
    fun rejectsDomesticSymbolAndKeepsMissingKey() {
        assertThatThrownBy { service.shortInterest(Symbol(Market.KR, "005930")) }
            .isInstanceOf(InvalidValueException::class.java)
        assertThat(reportCalls).isZero()

        failure = SecretMissingException("Massive 키가 등록되어 있지 않습니다")
        assertThatThrownBy { service.shortInterest(nvidia) }
            .isInstanceOf(SecretMissingException::class.java)
    }

    @Test
    @DisplayName("같은 종목을 동시에 물어도 출처는 한 번만 부름")
    fun concurrentRequestsShareOneFetch() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        beforeAnswer = {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
        }

        Executors.newVirtualThreadPerTaskExecutor().use { executor ->
            val first = executor.submit<ShortInterestView> { service.shortInterest(nvidia) }
            entered.await(5, TimeUnit.SECONDS)
            val second = executor.submit<ShortInterestView> { service.shortInterest(nvidia) }
            release.countDown()

            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(second.get(5, TimeUnit.SECONDS))
        }
        assertThat(reportCalls).isEqualTo(1)
    }
}
