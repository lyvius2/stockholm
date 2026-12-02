package banghak.stock.shared.util

import java.time.Duration

/**
 * 외부 API 호출 사이에 최소 간격을 두는 직렬화 지점.
 * 한도를 공개하지 않거나 초당 횟수를 제한하는 출처를 부를 때, 호출 직전에 [await]를 부르면 간격이 모자란 만큼 기다림.
 * 수집은 스케줄러 스레드 하나에서 실행되므로 짧게 잠가도 다른 일을 막지 않음.
 */
class CallPacer(private val minInterval: Duration) {
    private var lastCallAtNanos: Long? = null

    @Synchronized
    fun await() {
        val last = lastCallAtNanos
        if (last != null) {
            val waitNanos = last + minInterval.toNanos() - System.nanoTime()
            if (waitNanos > 0) Thread.sleep(Duration.ofNanos(waitNanos))
        }
        lastCallAtNanos = System.nanoTime()
    }
}
