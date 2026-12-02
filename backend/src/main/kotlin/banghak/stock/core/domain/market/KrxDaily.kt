package banghak.stock.core.domain.market

import java.math.BigDecimal
import java.time.LocalDate

/** 한국거래소의 주식 시장 구분. */
enum class KrxBoard {
    KOSPI,
    KOSDAQ,
}

/** 한국거래소의 지수 계열. */
enum class KrxIndexFamily {
    KOSPI,
    KOSDAQ,
    KRX,
}

/**
 * 한국거래소가 확정한 종목의 하루 시세(국내만, 금액은 모두 원화).
 * 거래소 원본을 그대로 담으며 수정주가가 아님.
 * 거래소가 값을 주지 않은 항목은 null임.
 *
 * @param code 6자리 단축코드
 * @param tradedValue 거래대금(원)
 * @param marketCap 시가총액(원)
 */
data class KrxStockDaily(
    val code: String,
    val day: LocalDate,
    val open: BigDecimal?,
    val high: BigDecimal?,
    val low: BigDecimal?,
    val close: BigDecimal?,
    val volume: BigDecimal?,
    val tradedValue: BigDecimal?,
    val marketCap: BigDecimal?,
    val listedShares: BigDecimal?,
)

/**
 * 한국거래소가 확정한 ETF의 하루 값(금액은 원화).
 *
 * @param nav 순자산가치. 원 단위 아래 소수가 있음
 * @param netAssets 순자산총액(원)
 * @param indexChangeRate 기초지수 등락률(퍼센트 값 그대로, 1.23은 1.23%)
 */
data class KrxEtfDaily(
    val code: String,
    val day: LocalDate,
    val close: BigDecimal?,
    val nav: BigDecimal?,
    val netAssets: BigDecimal?,
    val indexName: String?,
    val indexClose: BigDecimal?,
    val indexChangeRate: BigDecimal?,
)

/**
 * 한국거래소가 확정한 지수의 하루 값.
 *
 * @param indexClass 거래소가 준 계열 구분(`KOSPI`·`KOSDAQ`·`KRX` 등)
 */
data class KrxIndexDaily(
    val indexClass: String,
    val name: String,
    val day: LocalDate,
    val open: BigDecimal?,
    val high: BigDecimal?,
    val low: BigDecimal?,
    val close: BigDecimal?,
    val volume: BigDecimal?,
    val tradedValue: BigDecimal?,
    val marketCap: BigDecimal?,
)
