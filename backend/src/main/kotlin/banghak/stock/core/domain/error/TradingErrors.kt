package banghak.stock.core.domain.error

import java.math.BigDecimal

/**
 * 증권사에 연결하지 못함(네트워크·5xx·서킷 열림).
 * 호출자는 재시도하거나 알림을 보냄.
 * 주문은 내지 않음.
 */
class BrokerUnavailableException(message: String, cause: Throwable? = null) :
    DomainException(message, cause)

/**
 * 증권사가 주문·정정·취소를 거부함.
 * 사용자에게 사유를 그대로 표시함.
 * 호가 단위가 맞지 않으면 토스가 돌려준 `tickSize`·`nearestPrices`를 함께 실어 화면이 제안 칩으로 표시함.
 * 값의 통화는 주문 시장의 통화임(error 패키지가 money에 의존하지 않도록 숫자만 담음).
 */
class OrderRejectedException(
    message: String,
    val tickSize: BigDecimal? = null,
    val nearestPrices: List<BigDecimal> = emptyList(),
) : DomainException(message)

/**
 * 주문 요청의 결과를 모름(타임아웃).
 * 재시도 전에 반드시 증권사에 조회해 확정함.
 */
class OrderResultUnknownException(message: String, cause: Throwable? = null) :
    DomainException(message, cause)

/**
 * 시세·캔들·환율을 받지 못함.
 * 조회는 마지막 캐시에 지연 표시를 붙여 보이고, 주문 경로는 멈춤.
 */
class MarketDataUnavailableException(message: String, cause: Throwable? = null) :
    DomainException(message, cause)

/**
 * 가드레일 위반으로 주문을 내지 않음.
 * 화면은 [violations] 목록을 그대로 표시함(규칙 이름과 사유).
 */
class GuardrailViolationException(val violations: List<String>) :
    DomainException("가드레일 위반: " + violations.joinToString("; "))

/**
 * 가드레일이 사람의 확인을 요구하는 노트를 남겼는데 확인하지 않았음.
 * 화면은 [notes]를 확인 창에 표시하고, 사람이 확인하면 규칙 이름을 붙여 다시 요청함.
 */
class ConfirmationRequiredException(val notes: List<String>) :
    DomainException("확인이 필요합니다: " + notes.joinToString("; "))

/**
 * 증권사가 요청을 거부함(허용 IP 미등록, 키 거부).
 * 재시도로 풀리지 않으므로 사용자에게 IP 등록·키 확인을 안내함.
 */
class BrokerAccessDeniedException(message: String) : DomainException(message)
