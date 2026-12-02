package banghak.stock.engine.adapter.`in`.scheduler

import banghak.stock.core.usecase.BackfillKrxDailyUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.LocalDate
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.annotation.Profile
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * 데몬을 띄울 때 `stockholm.krx.backfill-from`에 날짜를 주면 그날부터의 과거 일별 시세를 받음.
 * 몇 시간이 걸리는 일이라 평소에는 돌지 않고, 받을 때만 값을 주어 실행함.
 * 다른 일을 막지 않게 따로 가상 스레드에서 돌며, 데몬을 내리면 멈추고 다시 주면 이어 감.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class KrxBackfillRunner(
    private val krx: BackfillKrxDailyUseCase,
    @Value("\${stockholm.krx.backfill-from:}") private val backfillFrom: String,
) {
    @EventListener(ApplicationReadyEvent::class)
    fun startIfRequested() {
        if (backfillFrom.isBlank()) return
        val from = LocalDate.parse(backfillFrom)
        Thread.ofVirtual().name("krx-backfill").start { krx.backfill(from) }
    }
}
