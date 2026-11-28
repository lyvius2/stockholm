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
