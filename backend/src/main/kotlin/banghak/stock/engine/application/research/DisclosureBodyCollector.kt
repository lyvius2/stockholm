package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.core.domain.knowledge.BodyStatus
import banghak.stock.core.domain.knowledge.DisclosureBodyRule
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.port.BodyBacklogQuery
import banghak.stock.core.port.DisclosureDocumentPort
import banghak.stock.core.port.DisclosureStorePort
import banghak.stock.core.usecase.CollectDisclosureBodiesUseCase
import banghak.stock.core.usecase.ReviseKnowledgeUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.Duration
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 제목만 등록해 둔 공시의 원문을 받아 지식 문서의 본문을 채움.
 * 공시 감시와 따로 돌아, 원문을 받지 못해도 새 공시의 기록과 알림이 늦어지지 않음.
 * 본문을 채워도 문서를 처음 수집한 시각은 그대로라, 기준 시점 검색의 결과가 달라지지 않음.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class DisclosureBodyCollector(
    private val source: DisclosureDocumentPort,
    private val store: DisclosureStorePort,
    private val library: ReviseKnowledgeUseCase,
    private val clock: Clock,
) : CollectDisclosureBodiesUseCase {
    override fun collect() {
        val backlog =
            store.awaitingBody(
                BodyBacklogQuery(
                    DisclosureBodyRule.COLLECTED,
                    clock.instant().minus(RETRY_AFTER),
                    BATCH_SIZE,
                )
            )
        for (disclosure in backlog) {
            if (!collectOne(disclosure)) return
        }
    }

    // 출처가 응답하지 않으면 남은 공시도 같은 이유로 실패할 것이므로 이번 실행을 멈춤
    private fun collectOne(disclosure: KrDisclosure): Boolean {
        val receiptNo = disclosure.entry.receiptNo
        return try {
            val body = source.body(disclosure.entry)?.focusedOn(disclosure.entry)
            if (body == null || body.isEmpty) {
                store.recordBody(receiptNo, BodyStatus.MISSING, clock.instant())
            } else {
                library.replaceText(
                    KrDisclosure.documentIdOf(receiptNo),
                    "${KrDisclosure.summaryLineOf(disclosure.entry)}\n\n${body.plainText()}",
                )
                store.recordBody(receiptNo, BodyStatus.DONE, clock.instant())
            }
            true
        } catch (e: SecretMissingException) {
            // 최초 구동 마법사에서 DART 키를 넣기 전에는 조용히 건너뜀
            false
        } catch (e: DisclosureUnavailableException) {
            store.recordBody(receiptNo, BodyStatus.FAILED, clock.instant())
            log.warn("공시 원문을 받지 못했다: {}", e.message)
            false
        }
    }

    companion object {
        private const val BATCH_SIZE = 10

        // 받지 못한 공시는 한 시간 뒤에 다시 받음.
        // 출처가 잠깐 죽은 동안 같은 공시로 시도 횟수를 다 쓰지 않게 함
        private val RETRY_AFTER: Duration = Duration.ofHours(1)
        private val log = LoggerFactory.getLogger(DisclosureBodyCollector::class.java)
    }
}
