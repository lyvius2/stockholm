package banghak.stock.engine.adapter.out.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import jakarta.persistence.EmbeddedId
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.io.Serializable
import java.math.BigDecimal
import java.time.Instant

@Embeddable
data class CandleKey(
    @Column(name = "market") val market: String,
    @Column(name = "code") val code: String,
    @Column(name = "interval") val interval: String,
    @Column(name = "open_time") val openTime: Instant,
) : Serializable

/**
 * 읽기 전용으로 사용함.
 * 쓰기는 jOOQ 일괄 upsert가 함.
 */
@Entity
@Table(name = "candle")
class CandleEntity(
    @EmbeddedId val key: CandleKey,
    @Column(nullable = false) val open: BigDecimal,
    @Column(nullable = false) val high: BigDecimal,
    @Column(nullable = false) val low: BigDecimal,
    @Column(nullable = false) val close: BigDecimal,
    @Column(nullable = false) val currency: String,
    @Column(nullable = false) val volume: BigDecimal,
)

@Embeddable
data class CandleSeriesKey(
    @Column(name = "market") val market: String,
    @Column(name = "code") val code: String,
    @Column(name = "interval") val interval: String,
) : Serializable

@Entity
@Table(name = "candle_coverage")
class CandleCoverageEntity(
    @EmbeddedId val key: CandleSeriesKey,
    @Column(name = "covered_from", nullable = false) var coveredFrom: Instant,
    @Column(name = "covered_to", nullable = false) var coveredTo: Instant,
    @Column(name = "reached_start", nullable = false) var reachedStart: Boolean,
    @Column(name = "updated_at", nullable = false) var updatedAt: Instant,
)

@Embeddable
data class MarketDateKey(
    @Column(name = "market") val market: String,
    @Column(name = "trading_date") val tradingDate: String,
) : Serializable

/**
 * 세션 목록은 JSON 문자열로 저장함(`sessions_json`).
 * 휴장일은 빈 배열.
 */
@Entity
@Table(name = "market_calendar")
class MarketCalendarEntity(
    @EmbeddedId val key: MarketDateKey,
    @Column(name = "sessions_json", nullable = false) var sessionsJson: String,
    @Column(name = "is_holiday", nullable = false) var isHoliday: Boolean,
    @Column(name = "fetched_at", nullable = false) var fetchedAt: Instant,
)

@Entity
@Table(name = "market_index_quote")
class MarketIndexQuoteEntity(
    @Id @Column(name = "index_code") val indexCode: String,
    @Column(nullable = false) var value: BigDecimal,
    @Column(name = "change_amount") var changeAmount: BigDecimal?,
    @Column(name = "change_ratio") var changeRatio: BigDecimal?,
    @Column(name = "as_of") var asOf: Instant?,
    @Column(nullable = false) var closed: Boolean,
    @Column(nullable = false) var source: String,
    @Column(name = "fetched_at", nullable = false) var fetchedAt: Instant,
)

@Embeddable
data class SymbolDateKey(
    @Column(name = "market") val market: String,
    @Column(name = "code") val code: String,
    @Column(name = "snapshot_date") val snapshotDate: String,
) : Serializable

/**
 * 종목·일자 단위의 수급 기록.
 * 값은 JSON 문자열 한 열에 둠(`metrics_json`).
 */
@Entity
@Table(name = "sentiment_snapshot")
class SentimentSnapshotEntity(
    @EmbeddedId val key: SymbolDateKey,
    @Column(name = "metrics_json", nullable = false) var metricsJson: String,
    @Column(name = "fetched_at", nullable = false) var fetchedAt: Instant,
)
