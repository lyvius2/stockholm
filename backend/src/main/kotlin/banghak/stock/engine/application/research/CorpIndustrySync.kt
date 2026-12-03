package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.port.CorpIndustryPort
import banghak.stock.core.port.CorpIndustryStorePort
import banghak.stock.core.usecase.SyncCorpIndustryUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 상장 법인의 업종 코드를 조금씩 받아 채움.
 * 법인마다 한 번만 물으면 되고(업종은 거의 바뀌지 않음), 한 번에 한 묶음씩 받아 DART 하루 한도를 남겨 둠.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class CorpIndustrySync(
    private val source: CorpIndustryPort,
    private val store: CorpIndustryStorePort,
    private val clock: Clock,
) : SyncCorpIndustryUseCase {
    override fun syncMissing() {
        val pending = store.corpsWithoutIndustry(BATCH_SIZE)
        if (pending.isEmpty()) return
        var saved = 0
        try {
            pending.forEach { corpCode ->
                store.saveIndustry(corpCode, source.industryCodeOf(corpCode), clock.instant())
                saved += 1
            }
        } catch (e: SecretMissingException) {
            // 최초 구동 마법사에서 DART 키를 넣기 전에는 조용히 건너뜀
            return
        } catch (e: DisclosureUnavailableException) {
            log.warn("법인 업종 코드를 받다가 멈췄다. 다음 실행에서 이어 간다: {}", e.message)
        }
        log.info("법인 업종 코드를 {}건 받았다", saved)
    }

    companion object {
        // 호출 사이 0.3초면 한 묶음에 두 분 반쯤 걸림.
        // 상장 법인 약 4천 개는 여남은 번에 끝남
        private const val BATCH_SIZE = 500
        private val log = LoggerFactory.getLogger(CorpIndustrySync::class.java)
    }
}
