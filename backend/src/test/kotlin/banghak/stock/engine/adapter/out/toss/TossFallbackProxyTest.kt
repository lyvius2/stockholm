package banghak.stock.engine.adapter.out.toss

import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.support.EngineDatabaseTest
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.aop.support.AopUtils
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import

/**
 * 토스 주문 어댑터의 fallback과 같은 모양(value class 인자, `@JvmName`, private)의 fallback이 실제 Spring 프록시에서 어떻게
 * 불리는지 확인함.
 * Resilience4j는 fallback을 찾지 못해도 경고만 남기고 원래 예외를 올리므로, 예외 종류가 아니라 fallback이 돌려준 값으로 실행 여부를 가림.
 * fallback이 원본 객체의 필드를 읽게 해, 필드가 빈 프록시가 아니라 원본에서 불렸는지도 함께 봄.
 */
@Import(PrivateFallbackProbe::class)
class TossFallbackProxyTest(@Autowired private val probe: PrivateFallbackProbe) :
    EngineDatabaseTest() {
    @Test
    @DisplayName("private fallback은 프록시를 거쳐도 실행되고, 원본 객체의 필드와 인자·원인 예외를 그대로 받음")
    fun privateFallbackRunsOnTarget() {
        assertThat(AopUtils.isCglibProxy(probe)).isTrue()

        val answer = probe.fail(TradingFixtures.user)

        assertThat(answer)
            .isEqualTo("${PrivateFallbackProbe.MARKER}|${TradingFixtures.user.value}|원래 호출 실패")
    }
}

/**
 * 언제나 실패하는 호출과, 원본 객체의 필드를 읽어 답하는 private fallback.
 * 다른 테스트 컨텍스트에 섞이지 않도록 컴포넌트 스캔 대상으로 두지 않고 이 테스트가 직접 들여옴.
 */
open class PrivateFallbackProbe {
    private val marker = MARKER

    @CircuitBreaker(name = "fallback-probe", fallbackMethod = "failed")
    open fun fail(userId: UserId): String = throw IllegalStateException("원래 호출 실패")

    @JvmName("failed")
    private fun failed(userId: UserId, cause: Throwable): String =
        "$marker|${userId.value}|${cause.message}"

    companion object {
        const val MARKER = "원본 객체의 필드"
    }
}
