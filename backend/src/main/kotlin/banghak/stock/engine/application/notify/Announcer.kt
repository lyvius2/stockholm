package banghak.stock.engine.application.notify

import banghak.stock.core.domain.account.UserStatus
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.notification.Notices
import banghak.stock.core.domain.notification.NotificationDraft
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.trading.FillIncrement
import banghak.stock.core.port.LotStorePort
import banghak.stock.core.port.StockMasterPort
import banghak.stock.core.port.UserAccountPort
import banghak.stock.core.port.WatchlistPort
import banghak.stock.core.usecase.AnnounceUseCase
import banghak.stock.core.usecase.NotifyUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager

/**
 * 생긴 일을 누구에게 알릴지 정해 알림 센터에 넘김.
 * 공시는 설치 공용으로 수집하지만 알림은 사용자마다 본인의 보유·관심 종목 것만 받음.
 * 다른 사용자가 무엇을 보유했는지는 알림의 내용이나 받는 사람 목록으로 드러나지 않음.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class Announcer(
    private val notifier: NotifyUseCase,
    private val users: UserAccountPort,
    private val watchlists: WatchlistPort,
    private val lots: LotStorePort,
    private val stocks: StockMasterPort,
) : AnnounceUseCase {
    private val afterCommitWorker: ExecutorService = Executors.newVirtualThreadPerTaskExecutor()

    // 체결 알림은 주문 기록 트랜잭션 안에서 불림.
    // 알림 저장이 실패해 그 트랜잭션이 되돌려지면 체결 기록을 잃으므로, 확정된 뒤 다른 스레드에서 따로 남김
    override fun filled(fill: FillIncrement) = afterCommit {
        announce { listOf(Notices.filled(fill, stocks.find(fill.symbol)?.name)) }
    }

    override fun disclosed(disclosure: KrDisclosure) {
        val symbol = disclosure.entry.symbol ?: return
        announce { interestedIn(symbol).map { Notices.disclosed(it, disclosure) } }
    }

    override fun pensionUpdated(dataset: PensionDataset) = announce {
        activeUsers().map { Notices.pensionUpdated(it, dataset) }
    }

    private fun interestedIn(symbol: Symbol): List<UserId> =
        activeUsers().filter { userId ->
            watchlists.items(userId).any { it.symbol == symbol } ||
                lots.openLots(userId, symbol.market).any { it.symbol == symbol }
        }

    private fun activeUsers(): List<UserId> =
        users.findAll().filter { it.status == UserStatus.ACTIVE }.map { it.userId }

    // 알림은 곁가지라 실패해도 부른 쪽의 일을 막지 않고 기록만 남김
    private fun announce(drafts: () -> List<NotificationDraft>) {
        try {
            drafts().forEach(notifier::notify)
        } catch (e: RuntimeException) {
            log.warn("알림을 남기지 못했다({})", e::class.simpleName)
        }
    }

    private fun afterCommit(action: () -> Unit) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return action()
        TransactionSynchronizationManager.registerSynchronization(
            object : TransactionSynchronization {
                override fun afterCommit() {
                    afterCommitWorker.execute(action)
                }
            }
        )
    }

    companion object {
        private val log = LoggerFactory.getLogger(Announcer::class.java)
    }
}
