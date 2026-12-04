package banghak.stock.engine.adapter.`in`.ws

import banghak.stock.core.domain.notification.NotificationDelivery
import banghak.stock.core.domain.trading.Candle
import banghak.stock.core.domain.trading.OrderBook
import banghak.stock.core.domain.trading.PriceChange
import banghak.stock.core.domain.trading.Quote
import banghak.stock.core.domain.trading.StreamMessage
import banghak.stock.engine.adapter.`in`.web.common.IndexTickerDto
import banghak.stock.engine.adapter.`in`.web.common.MoneyDto
import banghak.stock.engine.adapter.`in`.web.common.SymbolDto
import banghak.stock.engine.adapter.`in`.web.notification.NotificationDto
import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.annotation.JsonProperty
import java.time.Instant

/**
 * 로컬 WebSocket 메시지.
 * 모양은 `protocol/schemas/stream`의 JSON Schema가 원본이며 화면 타입은 거기서 생성함.
 */
data class StreamClientMessage(val type: String = "", val symbols: List<SymbolDto> = emptyList())

/**
 * 전 거래일 종가 대비 등락.
 * rate는 비율(0.0123 = 1.23%)이며 기준 종가가 0이면 null.
 */
data class PriceChangeDto(val amount: MoneyDto, val rate: String?) {
    companion object {
        fun of(change: PriceChange) =
            PriceChangeDto(MoneyDto.of(change.amount), change.rate?.ratio?.toPlainString())
    }
}

data class QuoteDto(val last: MoneyDto, val asOf: Instant, val change: PriceChangeDto? = null)

data class LevelDto(val price: MoneyDto, val quantity: String)

data class OrderBookDto(val asks: List<LevelDto>, val bids: List<LevelDto>, val asOf: Instant)

data class CandleDto(
    val openTime: Instant,
    val open: MoneyDto,
    val high: MoneyDto,
    val low: MoneyDto,
    val close: MoneyDto,
    val volume: String,
)

data class FeedStateDto(
    @get:JsonProperty("isLive") val isLive: Boolean,
    val unavailableSymbols: List<SymbolDto>,
)

/** 이 연결의 사용자에게 온 새 알림과 보이는 방법. */
data class NotificationArrivalDto(
    val item: NotificationDto,
    @get:JsonProperty("isRecorded") val isRecorded: Boolean,
    val showsToast: Boolean,
    val showsSystem: Boolean,
)

@JsonInclude(JsonInclude.Include.NON_NULL)
data class StreamServerMessage(
    val type: String,
    val symbol: SymbolDto? = null,
    val quote: QuoteDto? = null,
    val orderBook: OrderBookDto? = null,
    val liveCandle: CandleDto? = null,
    val feedState: FeedStateDto? = null,
    val indexTicker: IndexTickerDto? = null,
    val notification: NotificationArrivalDto? = null,
) {
    companion object {
        fun of(delivery: NotificationDelivery) =
            StreamServerMessage(
                "notification",
                notification =
                    NotificationArrivalDto(
                        NotificationDto.of(delivery.notification),
                        delivery.route.isRecorded,
                        delivery.route.showsToast,
                        delivery.route.showsSystem,
                    ),
            )

        fun of(message: StreamMessage): StreamServerMessage =
            when (message) {
                is StreamMessage.QuoteUpdate -> quote(message.quote, message.change)
                is StreamMessage.OrderBookUpdate -> orderBook(message.orderBook)
                is StreamMessage.LiveCandleUpdate -> liveCandle(message.candle)
                is StreamMessage.IndexTickerUpdate ->
                    StreamServerMessage(
                        "indexTicker",
                        indexTicker = IndexTickerDto.of(message.ticker),
                    )
                is StreamMessage.MarketFeedState ->
                    StreamServerMessage(
                        "feedState",
                        feedState =
                            FeedStateDto(
                                message.isLive,
                                message.unavailableSymbols.map(SymbolDto::of),
                            ),
                    )
            }

        private fun quote(quote: Quote, change: PriceChange?) =
            StreamServerMessage(
                "quote",
                SymbolDto.of(quote.symbol),
                quote =
                    QuoteDto(MoneyDto.of(quote.last), quote.asOf, change?.let(PriceChangeDto::of)),
            )

        private fun orderBook(book: OrderBook) =
            StreamServerMessage(
                "orderBook",
                SymbolDto.of(book.symbol),
                orderBook =
                    OrderBookDto(book.asks.map(::levelOf), book.bids.map(::levelOf), book.asOf),
            )

        private fun liveCandle(candle: Candle) =
            StreamServerMessage(
                "liveCandle",
                SymbolDto.of(candle.symbol),
                liveCandle =
                    CandleDto(
                        candle.openTime,
                        MoneyDto.of(candle.open),
                        MoneyDto.of(candle.high),
                        MoneyDto.of(candle.low),
                        MoneyDto.of(candle.close),
                        candle.volume.toString(),
                    ),
            )

        private fun levelOf(level: OrderBook.Level) =
            LevelDto(MoneyDto.of(level.price), level.quantity.toString())
    }
}
