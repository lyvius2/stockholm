package banghak.stock.core.domain.trading

import banghak.stock.core.domain.account.TossDecision
import banghak.stock.core.domain.account.UserAccount
import banghak.stock.core.domain.account.UserStatus
import banghak.stock.core.domain.automation.StrategyId
import banghak.stock.core.domain.identity.DeviceId
import banghak.stock.core.domain.identity.Role
import banghak.stock.core.domain.identity.Ulid
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import java.time.Instant
import java.time.LocalDate

/** 주문 테스트 공용 재료. */
object TradingFixtures {
    val now: Instant = Instant.parse("2026-09-28T01:00:00Z")
    val ulid: Ulid = Ulid.of(now, ByteArray(10))
    val user: UserId = UserId.from(ulid)
    val device: DeviceId = DeviceId.from(ulid)
    val samsung: Symbol = Symbol(Market.KR, "005930")
    val nvidia: Symbol = Symbol(Market.US, "NVDA")
    val manual: ManualTrigger = ManualTrigger(device)
    val autoBuy: AutoBuyTrigger =
        AutoBuyTrigger(StrategyId("momentum"), LocalDate.of(2026, 9, 28), 1)

    fun krw(amount: String): Money = Money.of(amount, Currency.KRW)

    fun usd(amount: String): Money = Money.of(amount, Currency.USD)

    fun account(userId: UserId = user, status: UserStatus = UserStatus.ACTIVE): UserAccount =
        UserAccount(
            userId,
            Role.ADMIN,
            userId.value.takeLast(6),
            "h",
            now,
            0,
            0,
            null,
            status,
            TossDecision.REGISTERED,
            false,
            null,
            null,
            now,
            now,
        )

    fun limitBuy(
        symbol: Symbol = samsung,
        price: Money = krw("70000"),
        quantity: Quantity = Quantity.of(10),
        trigger: OrderTrigger = manual,
        origin: OrderOrigin = OrderOrigin.MANUAL,
        timeInForce: TimeInForce = TimeInForce.DAY,
    ): OrderIntent =
        OrderIntent(
            user,
            symbol,
            OrderSide.BUY,
            OrderKind.LIMIT,
            timeInForce,
            price,
            quantity,
            null,
            origin,
            trigger,
            now,
        )

    fun brokerRecord(
        intent: OrderIntent = limitBuy(),
        status: OrderStatus = OrderStatus.PENDING,
        filled: Quantity = Quantity.ZERO,
        brokerOrderId: String = "B-1",
    ): BrokerOrderRecord =
        BrokerOrderRecord(
            brokerOrderId = brokerOrderId,
            symbol = intent.symbol,
            side = intent.side,
            kind = intent.kind,
            timeInForce = intent.timeInForce,
            limitPrice = intent.limitPrice,
            quantity = intent.quantity,
            orderAmount = intent.orderAmount,
            status = status,
            filledQuantity = filled,
            averageFilledPrice = null,
            filledAmount = null,
            fee = null,
            tax = null,
            orderedAt = now,
            filledAt = null,
            canceledAt = null,
        )

    /**
     * 화면 목록용 주문 한 줄.
     * 국내 삼성전자 지정가 매수 10주, 4주 체결.
     */
    fun orderListing(brokerOrderId: String = "B-1"): OrderListing =
        OrderListing(
            brokerOrderId = brokerOrderId,
            replacesBrokerOrderId = null,
            symbol = samsung,
            side = OrderSide.BUY,
            kind = OrderKind.LIMIT,
            timeInForce = TimeInForce.DAY,
            limitPrice = Money.of("74200", Currency.KRW),
            quantity = Quantity.of(10),
            orderAmount = null,
            status = OrderStatus.PARTIALLY_FILLED,
            filledQuantity = Quantity.of(4),
            averageFilledPrice = Money.of("74200", Currency.KRW),
            filledAmount = Money.of("296800", Currency.KRW),
            origin = OrderOrigin.MANUAL,
            isPlacedByStockholm = true,
            orderedAt = now,
            updatedAt = now,
            closedAt = null,
        )

    fun brokerOrder(
        intent: OrderIntent = limitBuy(),
        status: OrderStatus = OrderStatus.PENDING,
        filled: Quantity = Quantity.ZERO,
        brokerOrderId: String = "B-1",
    ): BrokerOrder =
        BrokerOrder(
            ClientOrderId.from(ulid),
            brokerOrderId,
            null,
            intent,
            status,
            filled,
            null,
            now,
        )
}
