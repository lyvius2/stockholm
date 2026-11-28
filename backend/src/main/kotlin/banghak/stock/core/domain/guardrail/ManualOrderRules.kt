package banghak.stock.core.domain.guardrail

import banghak.stock.core.domain.guardrail.GuardrailFinding.Clear
import banghak.stock.core.domain.guardrail.GuardrailFinding.Note
import banghak.stock.core.domain.guardrail.GuardrailFinding.Violation
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.MarketSession
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.ExchangeRate
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.trading.OrderIntent
import banghak.stock.core.domain.trading.OrderKind
import banghak.stock.core.domain.trading.OrderSide
import java.time.Duration
import java.time.Instant

/**
 * 오래된 스냅샷으로는 주문하지 않음.
 * 정확히 [maxAge]만큼 지난 스냅샷은 아직 유효함.
 */
class SnapshotFreshness(private val maxAge: Duration = GuardrailDefaults.SNAPSHOT_MAX_AGE) :
    Guardrail {
    override val name = "SnapshotFreshness"

    override fun check(context: GuardrailContext): GuardrailFinding =
        if (context.snapshot.isStale(context.now, maxAge))
            Violation(name, "계좌 스냅샷이 ${maxAge.seconds}초보다 오래되었습니다")
        else Clear
}

/**
 * 장이 열려 있어야 주문함.
 * 정규장 밖(데이마켓·프리·애프터)에서는 지정가만 허용함.
 */
class SessionOpen : Guardrail {
    override val name = "SessionOpen"

    override fun check(context: GuardrailContext): GuardrailFinding {
        val session = context.tradingDay.sessionAt(context.now)
        if (session == MarketSession.CLOSED) return Violation(name, "장이 열려 있지 않습니다")
        if (session != MarketSession.REGULAR && context.intent.kind != OrderKind.LIMIT)
            return Violation(name, "정규장 밖에서는 지정가 주문만 낼 수 있습니다: $session")
        return Clear
    }
}

/**
 * 시장가 주문의 범위.
 * 토스는 시장가를 미국 소수점 매도와 미국 금액 매수에만 허용하고, 정규장 시작부터 종료 1시간 전까지만 받음.
 * 자동 주문의 시장가는 무조건 거부함.
 */
class MarketOrderScope : Guardrail {
    override val name = "MarketOrderScope"

    override fun appliesTo(intent: OrderIntent): Boolean = intent.kind == OrderKind.MARKET

    override fun check(context: GuardrailContext): GuardrailFinding {
        val intent = context.intent
        if (intent.isAutomatic) return Violation(name, "자동 주문은 시장가로 낼 수 없습니다")
        if (intent.market != Market.US) return Violation(name, "시장가 주문은 미국 시장에서만 낼 수 있습니다")
        if (intent.side == OrderSide.SELL && intent.quantity?.isWholeShares != false)
            return Violation(name, "미국 시장가 매도는 소수점 보유분에만 쓸 수 있습니다. 정수 주수는 지정가로 내세요")
        val regular =
            context.tradingDay.window(MarketSession.REGULAR)
                ?: return Violation(name, "오늘은 정규장이 없습니다")
        // 종료 정확히 1시간 전까지는 접수하고 그 뒤는 거부함
        val lastAccepted = regular.end.minus(GuardrailDefaults.MARKET_ORDER_CLOSING_MARGIN)
        if (context.now.isBefore(regular.start) || context.now.isAfter(lastAccepted))
            return Violation(name, "시장가 주문은 정규장 시작부터 종료 1시간 전까지만 낼 수 있습니다")
        return Clear
    }
}

/** 같은 종목의 반대 방향 미체결이 있으면 토스가 409로 거부하므로 미리 막음. */
class OppositeSideOpenOrder : Guardrail {
    override val name = "OppositeSideOpenOrder"

    override fun check(context: GuardrailContext): GuardrailFinding {
        val intent = context.intent
        val opposite =
            context.snapshot.openOrders.any {
                it.isOpen && it.symbol == intent.symbol && it.side != intent.side
            }
        return if (opposite) Violation(name, "같은 종목에 반대 방향 미체결 주문이 있습니다") else Clear
    }
}

/**
 * 이중 주문 방지.
 * 같은 멱등 키의 주문이 오늘 이미 있으면(체결·취소 포함) 수동·자동 모두 거부함.
 * 같은 종목·방향 미체결은 자동 주문이면 거부하고, 수동 주문은 사람이 알고 내는 것일 수 있어 노트만 남김.
 */
class DuplicateIntent : Guardrail {
    override val name = "DuplicateIntent"

    override fun check(context: GuardrailContext): GuardrailFinding {
        val intent = context.intent
        val sameKey = context.todayOrders.any { it.clientOrderId == context.clientOrderId }
        if (sameKey) return Violation(name, "같은 멱등 키(${context.clientOrderId})로 낸 주문이 오늘 이미 있습니다")
        val sameSideOpen =
            context.snapshot.openOrders.any {
                it.isOpen && it.symbol == intent.symbol && it.side == intent.side
            }
        if (!sameSideOpen) return Clear
        return if (intent.isAutomatic) Violation(name, "같은 종목·방향의 미체결 주문이 이미 있습니다")
        else Note(name, "같은 종목·방향의 미체결 주문이 이미 있습니다")
    }
}

/**
 * 고액 주문.
 * 원화 환산 1억원 이상이면 확인 노트(토스 `confirmHighValueOrder` 필수), 30억원을 넘으면 거부함.
 * 해외 주문은 환율이 있어야 판정할 수 있고, 시장가 매도는 현재가가 있어야 금액을 알 수 있음.
 */
class HighValueOrder : Guardrail {
    override val name = NAME

    override fun check(context: GuardrailContext): GuardrailFinding = judge(notionalInKrw(context))

    // 오래된 현재가·환율로 금액을 낮게 잡으면 확인 노트나 30억 제한을 놓치므로 신선한 값만 사용함
    private fun notionalInKrw(context: GuardrailContext): Money? {
        val intent = context.intent
        val needsQuote = intent.kind == OrderKind.MARKET && intent.side == OrderSide.SELL
        val quote =
            context.quote?.takeIf { isFresh(it.asOf, GuardrailDefaults.QUOTE_MAX_AGE, context.now) }
        if (needsQuote && quote == null) return null
        return toKrw(intent.notional(quote?.last), context.fxToKrw, context.now)
    }

    companion object {
        /** 이 노트를 사람이 확인하면 증권사에 고액 확인(`confirmHighValueOrder`)을 보냄. */
        const val NAME = "HighValueOrder"

        /**
         * 원화 환산 주문 금액으로 고액 여부를 판정함.
         * 금액을 모르면(신선한 현재가·환율 없음) 거부함.
         */
        fun judge(notionalKrw: Money?): GuardrailFinding {
            if (notionalKrw == null) return Violation(NAME, "주문 금액을 계산할 최신 현재가·환율이 없습니다")
            if (notionalKrw > GuardrailDefaults.MAX_ORDER_VALUE)
                return Violation(
                    NAME,
                    "30억원을 넘는 주문은 낼 수 없습니다",
                    GuardrailDefaults.MAX_ORDER_VALUE,
                    notionalKrw,
                )
            if (notionalKrw >= GuardrailDefaults.HIGH_VALUE_ORDER)
                return Note(NAME, "1억원 이상 고액 주문입니다. 확인이 필요합니다")
            return Clear
        }

        /**
         * 원화로 환산함.
         * 해외 금액인데 신선한 환율이 없으면 null.
         */
        fun toKrw(notional: Money, fxToKrw: ExchangeRate?, now: Instant): Money? {
            if (notional.currency == Currency.KRW) return notional
            val fx =
                fxToKrw?.takeIf {
                    it.from == notional.currency &&
                        it.to == Currency.KRW &&
                        isFresh(it.asOf, GuardrailDefaults.FX_MAX_AGE, now)
                } ?: return null
            return notional.convert(fx)
        }
    }
}

/**
 * 수동 주문(F1)에 거는 규칙 묶음.
 * 한도 규칙은 자동 주문에만 걸리므로 여기 없음.
 */
object ManualOrderGuardrails {
    fun standard(): GuardrailChain =
        GuardrailChain(
            listOf(
                SnapshotFreshness(),
                SessionOpen(),
                MarketOrderScope(),
                OppositeSideOpenOrder(),
                DuplicateIntent(),
                HighValueOrder(),
            )
        )
}

private fun isFresh(asOf: Instant, maxAge: Duration, now: Instant): Boolean =
    Duration.between(asOf, now) <= maxAge
