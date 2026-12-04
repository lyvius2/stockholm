package banghak.stock.engine.application.notify

import banghak.stock.core.domain.account.NotificationKind
import banghak.stock.core.domain.account.UserStatus
import banghak.stock.core.domain.identity.Ulid
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.market.WatchlistGroup
import banghak.stock.core.domain.market.WatchlistItem
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.notification.NotificationDraft
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.pension.PensionSource
import banghak.stock.core.domain.portfolio.PortfolioFixtures
import banghak.stock.core.domain.trading.FillIncrement
import banghak.stock.core.domain.trading.OrderOrigin
import banghak.stock.core.domain.trading.OrderSide
import banghak.stock.core.domain.trading.Quantity
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.usecase.NotifyUseCase
import banghak.stock.support.fakes.MemoryLotStore
import banghak.stock.support.fakes.MemoryStockMaster
import banghak.stock.support.fakes.MemoryUserAccountPort
import banghak.stock.support.fakes.MemoryWatchlist
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class AnnouncerTest {
    private val now = TradingFixtures.now
    private val walter = TradingFixtures.user
    private val jimin = userOf(7)
    private val suspended = userOf(8)
    private val samsung = TradingFixtures.samsung
    private val hynix = Symbol(samsung.market, "000660")
    private val notified = mutableListOf<NotificationDraft>()
    private var failure: RuntimeException? = null
    private val notifier =
        object : NotifyUseCase {
            override fun notify(draft: NotificationDraft) {
                failure?.let { throw it }
                notified += draft
            }
        }
    private val users = MemoryUserAccountPort()
    private val watchlists = MemoryWatchlist()
    private val lots = MemoryLotStore()
    private val announcer = Announcer(notifier, users, watchlists, lots, MemoryStockMaster())

    init {
        users.save(TradingFixtures.account(walter))
        users.save(TradingFixtures.account(jimin))
        users.save(TradingFixtures.account(suspended, UserStatus.SUSPENDED))
    }

    @Test
    @DisplayName("공시는 그 종목을 보유했거나 관심종목에 넣은 사용자에게만 알리고, 다른 종목만 가진 사용자에게는 알리지 않음")
    fun disclosureGoesToHoldersAndWatchers() {
        lots.lots += PortfolioFixtures.lot(symbol = samsung)
        watch(jimin, hynix)

        announcer.disclosed(disclosure(samsung))
        assertThat(notified.map { it.userId }).containsExactly(walter)

        watch(jimin, samsung)
        announcer.disclosed(disclosure(samsung, "20261204000002"))
        assertThat(notified.map { it.userId }).containsExactly(walter, walter, jimin)
        assertThat(notified).allMatch { it.kind == NotificationKind.DISCLOSURE }
    }

    @Test
    @DisplayName("다 판 종목과 정지된 사용자, 비상장 법인의 공시는 알리지 않음")
    fun skipsClosedLotsSuspendedUsersAndUnlisted() {
        lots.lots += PortfolioFixtures.lot(symbol = samsung, remaining = "0")
        watch(suspended, samsung)

        announcer.disclosed(disclosure(samsung))
        announcer.disclosed(disclosure(null))

        assertThat(notified).isEmpty()
    }

    @Test
    @DisplayName("연기금 자료 갱신은 정지되지 않은 모든 사용자에게 알림")
    fun pensionGoesToEveryActiveUser() {
        announcer.pensionUpdated(
            PensionDataset(
                PensionSource.EDGAR_13F,
                "0001608046-26-000010",
                LocalDate.of(2026, 9, 30),
                LocalDate.of(2026, 11, 14),
                "13F-HR",
            )
        )

        assertThat(notified.map { it.userId }).containsExactlyInAnyOrder(walter, jimin)
    }

    @Test
    @DisplayName("체결은 주문의 주인에게만 알리고, 종목 마스터에 없는 종목은 코드로 적음")
    fun fillGoesToOwner() {
        announcer.filled(fill())

        assertThat(notified.single().userId).isEqualTo(walter)
        assertThat(notified.single().title).isEqualTo("매수 체결 · 005930 10주 @74,200원")
    }

    @Test
    @DisplayName("알림을 남기지 못해도 부른 쪽으로 예외를 올리지 않음")
    fun swallowsNotificationFailure() {
        failure = IllegalStateException("저장 실패")
        watch(jimin, samsung)

        announcer.disclosed(disclosure(samsung))
        announcer.filled(fill())

        assertThat(notified).isEmpty()
    }

    private fun userOf(seed: Int): UserId =
        UserId.from(Ulid.of(now, ByteArray(10) { seed.toByte() }))

    private fun watch(userId: UserId, symbol: Symbol) {
        val groupId = "g-${userId.value.takeLast(4)}"
        watchlists.saveGroup(userId, WatchlistGroup(groupId, "관심", 0, now))
        watchlists.saveItem(userId, WatchlistItem(groupId, symbol, 0, now))
    }

    private fun disclosure(symbol: Symbol?, receiptNo: String = "20261204000001") =
        KrDisclosure(
            KrDisclosureEntry(
                receiptNo,
                "00126380",
                "삼성전자",
                symbol,
                "주식소각결정",
                "삼성전자",
                LocalDate.of(2026, 12, 4),
                "",
            ),
            DisclosureCategory.GOOD,
            now,
        )

    private fun fill() =
        FillIncrement(
            walter,
            "B-1",
            samsung,
            OrderSide.BUY,
            Quantity.of(10),
            Money.of(742000, Currency.KRW),
            Money.zero(Currency.KRW),
            Money.zero(Currency.KRW),
            OrderOrigin.MANUAL,
            now,
        )
}
