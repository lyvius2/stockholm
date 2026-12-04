package banghak.stock.engine.application.trading

import banghak.stock.core.domain.error.BrokerAccessDeniedException
import banghak.stock.core.domain.error.BrokerUnavailableException
import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.domain.trading.OrderTicket
import banghak.stock.core.domain.trading.PriceLimits
import banghak.stock.core.domain.trading.Quantity
import banghak.stock.core.port.MarketDataPort
import banghak.stock.core.port.TradingPort
import banghak.stock.core.usecase.LookupOrderTicketUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 주문 모달에 보일 주문 가능 정보를 모음.
 * 매수 가능 금액·판매 가능 수량은 받지 못하면 예외가 그대로 올라감.
 * 상하한가·수수료율은 참고 정보라 받지 못해도(연결 실패·한도·인증 거부 모두) 비워 두고 나머지를 돌려줌.
 * 상하한가는 admin 키로 받으므로 admin 키가 거부돼도 본인 계좌 정보는 보여야 함.
 * 키·허용 IP 문제는 필수 정보 조회가 같은 예외로 드러냄.
 * 여기 값은 화면 안내용이며 주문을 막는 판단은 가드레일과 토스가 함.
 * 최대 매수 가능 수량은 방금 받은 정보를 1분까지 다시 써서 계산함.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class OrderTicketService(
    private val trading: TradingPort,
    private val marketData: MarketDataPort,
    private val clock: Clock,
) : LookupOrderTicketUseCase {
    private val recentTickets = ConcurrentHashMap<TicketKey, RecentTicket>()

    override fun ticket(userId: UserId, symbol: Symbol): OrderTicket {
        val ticket =
            OrderTicket(
                symbol = symbol,
                buyingPower = trading.buyingPower(userId, symbol.market.currency),
                sellableQuantity = trading.sellableQuantity(userId, symbol),
                priceLimits = priceLimitsOf(symbol),
                commissionRate = commissionRateOf(userId, symbol.market),
            )
        recentTickets[TicketKey(userId, symbol)] = RecentTicket(ticket, clock.instant())
        return ticket
    }

    // 가격을 입력할 때마다 불리므로 방금 받은 주문 가능 정보로 계산해 토스 계좌 조회(초당 1회 한도)를 아낌
    override fun buyableQuantity(userId: UserId, symbol: Symbol, price: Money): Quantity {
        val recent = recentTickets[TicketKey(userId, symbol)]
        val ticket =
            recent?.takeIf { it.isFreshAt(clock.instant()) }?.ticket ?: ticket(userId, symbol)
        return ticket.buyableQuantity(price)
    }

    private data class TicketKey(val userId: UserId, val symbol: Symbol)

    private data class RecentTicket(val ticket: OrderTicket, val fetchedAt: Instant) {
        fun isFreshAt(now: Instant): Boolean = Duration.between(fetchedAt, now) < TICKET_REUSE
    }

    private fun priceLimitsOf(symbol: Symbol): PriceLimits? =
        try {
            marketData.priceLimits(symbol)
        } catch (e: MarketDataUnavailableException) {
            unavailable("상하한가", e)
        } catch (e: BrokerAccessDeniedException) {
            unavailable("상하한가", e)
        }

    // 수수료 적용 기간은 KST 날짜 기준임
    private fun commissionRateOf(userId: UserId, market: Market): Percent? {
        val today = clock.instant().atZone(Market.KR.zone).toLocalDate()
        return try {
            trading
                .commissionRates(userId)
                .firstOrNull { it.market == market && it.isEffectiveOn(today) }
                ?.rate
        } catch (e: BrokerUnavailableException) {
            unavailable("수수료율", e)
        } catch (e: BrokerAccessDeniedException) {
            unavailable("수수료율", e)
        }
    }

    private fun unavailable(label: String, cause: DomainException): Nothing? {
        log.warn("주문 가능 정보 중 {} 항목을 가져오지 못해 비워 둔다({})", label, cause::class.simpleName)
        return null
    }

    companion object {
        private val TICKET_REUSE: Duration = Duration.ofSeconds(60)
        private val log = LoggerFactory.getLogger(OrderTicketService::class.java)
    }
}
