package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.port.CorpDirectoryPort
import banghak.stock.core.port.CorpDirectoryStorePort
import banghak.stock.core.usecase.SyncCorpDirectoryUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.Duration
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/** 국내 법인 고유번호 대응을 일주일에 한 번 다시 받음. */
@Service
@Profile(RuntimeProfiles.ENGINE)
class CorpDirectorySync(
    private val source: CorpDirectoryPort,
    private val store: CorpDirectoryStorePort,
    private val clock: Clock,
) : SyncCorpDirectoryUseCase {
    override fun syncIfStale() {
        val last = store.lastSyncedAt()
        if (last != null && Duration.between(last, clock.instant()) < SYNC_INTERVAL) return
        try {
            val corps = source.listedCorps()
            // 빈 목록으로 바꾸면 모든 대응이 지워지므로 받은 것이 없으면 그대로 둠
            if (corps.isEmpty()) return
            store.replace(corps, clock.instant())
            log.info("법인 고유번호 대응을 갱신했다(상장 법인 {}개)", corps.size)
        } catch (e: SecretMissingException) {
            // 최초 구동 마법사에서 DART 키를 넣기 전에는 조용히 건너뜀
        } catch (e: DisclosureUnavailableException) {
            log.warn("법인 고유번호 목록을 받지 못했다: {}", e.message)
        }
    }

    companion object {
        // 상장·상장폐지·종목코드 변경은 드물어 일주일에 한 번이면 충분함
        private val SYNC_INTERVAL: Duration = Duration.ofDays(7)
        private val log = LoggerFactory.getLogger(CorpDirectorySync::class.java)
    }
}
