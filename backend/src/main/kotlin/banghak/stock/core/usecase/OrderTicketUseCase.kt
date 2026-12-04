package banghak.stock.core.usecase

import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.trading.OrderTicket
import banghak.stock.core.domain.trading.Quantity

/** 주문 모달에 보일 주문 가능 정보(매수 가능 금액·판매 가능 수량·상하한가·수수료율). */
interface LookupOrderTicketUseCase {
    /**
     * 본인 계좌 기준으로 조회함.
     *
     * @param userId 조회하는 사용자
     * @param symbol 주문하려는 종목
     * @return 주문 가능 정보. 상하한가·수수료율은 받지 못하면 비어 있음
     * @throws banghak.stock.core.domain.error.BrokerUnavailableException 계좌 정보를 받지 못하면 발생함
     */
    fun ticket(userId: UserId, symbol: Symbol): OrderTicket

    /**
     * 본인 계좌의 매수 가능 금액으로 [price]에 살 수 있는 가장 많은 주수를 계산함.
     * 방금 조회한 주문 가능 정보가 있으면 그것으로 계산하고, 없거나 오래됐으면 새로 조회함.
     *
     * @param userId 조회하는 사용자
     * @param symbol 주문하려는 종목
     * @param price 한 주의 지정가
     * @return 살 수 있는 가장 많은 정수 주수
     * @throws banghak.stock.core.domain.error.BrokerUnavailableException 계좌 정보를 받지 못하면 발생함
     * @throws banghak.stock.core.domain.error.InvalidValueException 가격이 0 이하이거나 통화가 시장과 다르면 발생함
     */
    fun buyableQuantity(userId: UserId, symbol: Symbol, price: Money): Quantity
}
