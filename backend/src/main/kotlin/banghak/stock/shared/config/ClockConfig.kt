package banghak.stock.shared.config

import java.time.Clock
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * 시간은 항상 이 `Clock`을 주입받아 사용함.
 * `Instant.now()`를 직접 호출하지 않음.
 */
@Configuration
class ClockConfig {
    @Bean fun clock(): Clock = Clock.systemUTC()
}
