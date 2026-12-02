package banghak.stock.core.domain.error

/**
 * core가 던지는 예외의 뿌리.
 * 호출자가 무엇을 할 수 있는지를 기준으로 분류함.
 */
abstract class DomainException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

/**
 * 값 객체 생성 실패.
 * 입력이 잘못된 것이므로 재시도하지 않음.
 */
class InvalidValueException(message: String) : DomainException(message)

/**
 * 통화가 다른 금액끼리 연산하려 함.
 * 국내·해외 한도를 섞는 코드 오류의 신호.
 */
class CurrencyMismatchException(message: String) : DomainException(message)

/**
 * 요청한 자원이 없음(404).
 * 사용자 경계 밖의 자원도 "없음"으로 답함.
 */
class NotFoundException(message: String) : DomainException(message)

/**
 * 지식 색인을 읽거나 쓰지 못함.
 * 색인은 원문에서 다시 만들 수 있으므로 원문은 잃지 않음.
 */
class KnowledgeIndexFailureException(message: String, cause: Throwable? = null) :
    DomainException(message, cause)

/**
 * 뉴스 피드를 받지 못했거나 읽을 수 없음.
 * 뉴스는 보조 자료이므로 그 피드만 건너뛰고 다음 수집 때 다시 시도함.
 */
class NewsUnavailableException(message: String, cause: Throwable? = null) :
    DomainException(message, cause)

/**
 * 공시 목록을 받지 못함(연결 실패·점검·한도 초과·키 문제).
 * 공시 감시만 멈추고 주문 경로와는 무관함.
 */
class DisclosureUnavailableException(message: String, cause: Throwable? = null) :
    DomainException(message, cause)
