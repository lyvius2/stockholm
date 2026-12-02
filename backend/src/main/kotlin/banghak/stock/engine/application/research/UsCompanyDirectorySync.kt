package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.port.UsCompanyDirectoryPort
import banghak.stock.core.port.UsCompanyDirectoryStorePort
import banghak.stock.core.usecase.SyncUsCompanyDirectoryUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.Duration
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/** 미국 티커와 CIK 대응을 하루에 한 번 다시 받음. */
@Service
@Profile(RuntimeProfiles.ENGINE)
class UsCompanyDirectorySync(
    private val source: UsCompanyDirectoryPort,
    private val store: UsCompanyDirectoryStorePort,
    private val clock: Clock,
) : SyncUsCompanyDirectoryUseCase {
    override fun syncIfStale() {
        val last = store.lastSyncedAt()
        if (last != null && Duration.between(last, clock.instant()) < SYNC_INTERVAL) return
        try {
            val companies = source.companies()
            // 빈 목록으로 바꾸면 모든 대응이 지워지므로 받은 것이 없으면 그대로 둠
            if (companies.isEmpty()) return
            store.replace(companies, clock.instant())
            log.info("미국 티커와 CIK 대응을 갱신했다(티커 {}개)", companies.size)
        } catch (e: SecretMissingException) {
            // 연락처 이메일은 선택 설정이라 없으면 조용히 건너뜀
        } catch (e: DisclosureUnavailableException) {
            log.warn("미국 티커 목록을 받지 못했다: {}", e.message)
        }
    }

    companion object {
        private val SYNC_INTERVAL: Duration = Duration.ofDays(1)
        private val log = LoggerFactory.getLogger(UsCompanyDirectorySync::class.java)
    }
}
