package banghak.stock.core.domain.error

/**
 * 제공자 한 곳이 답하지 못함(시간 초과·호출 한도·서버 오류·키 거부).
 * 경로의 다음 제공자로 넘어감.
 */
class LlmProviderException(message: String, cause: Throwable? = null) :
    DomainException(message, cause)

/**
 * 쓸 수 있는 경로가 모두 답하지 못함.
 * 돈이 걸린 판단은 하지 않은 것으로 다루어야 함(급등 재료 확인이면 매수하지 않고, 매도 판단이면 보류함).
 */
class LlmUnavailableException(message: String) : DomainException(message)
