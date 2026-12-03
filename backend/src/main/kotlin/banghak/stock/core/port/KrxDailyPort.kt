package banghak.stock.core.port

import banghak.stock.core.domain.market.KrxBoard
import banghak.stock.core.domain.market.KrxEtfDaily
import banghak.stock.core.domain.market.KrxIndexDaily
import banghak.stock.core.domain.market.KrxIndexFamily
import banghak.stock.core.domain.market.KrxStockDaily
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.NavigableMap

/**
 * 한국거래소 일별 확정치의 출처.
 * 휴장일이거나 아직 자료가 열리지 않은 날은 빈 목록을 돌려줌.
 * 키가 없으면 SecretMissingException, 받지 못하면 MarketDataUnavailableException을 던짐.
 */
interface KrxDailyPort {
    fun stocks(board: KrxBoard, day: LocalDate): List<KrxStockDaily>

    fun etfs(day: LocalDate): List<KrxEtfDaily>

    fun indexes(family: KrxIndexFamily, day: LocalDate): List<KrxIndexDaily>
}

/**
 * 한국거래소 일별 확정치의 저장소.
 * 설치 공용 캐시임.
 */
interface KrxDailyStorePort {
    fun saveStocks(rows: List<KrxStockDaily>, at: Instant)

    fun saveEtfs(rows: List<KrxEtfDaily>, at: Instant)

    fun saveIndexes(rows: List<KrxIndexDaily>, at: Instant)

    /** [from]부터 [to]까지 중 주식 시세를 이미 저장한 날. */
    fun collectedDays(from: LocalDate, to: LocalDate): Set<LocalDate>

    /** [code] 종목의 [from]부터 [to]까지 거래일별 종가(수정주가 아님). */
    fun stockCloses(
        code: String,
        from: LocalDate,
        to: LocalDate,
    ): NavigableMap<LocalDate, BigDecimal>
}
