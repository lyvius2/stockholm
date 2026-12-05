package banghak.stock.engine.adapter.out.toss

import com.fasterxml.jackson.annotation.JsonProperty
import java.math.BigDecimal

/**
 * 토스 성공 응답 봉투.
 * 실패는 `error` 봉투로 오며 [TossResponses]가 도메인 예외로 바꿈.
 */
data class TossEnvelope<T>(val result: T? = null)

data class TossErrorEnvelope(val error: TossErrorBody? = null)

data class TossErrorBody(val code: String = "", val message: String = "")

data class TossTokenResponse(
    @JsonProperty("access_token") val accessToken: String = "",
    @JsonProperty("token_type") val tokenType: String = "",
    @JsonProperty("expires_in") val expiresIn: Long = 0,
)

/**
 * 가격·수량·금액 필드는 기본값을 두지 않음.
 * 성공 응답에서 빠진 값을 0으로 읽지 않고 어댑터가 조회 실패로 올림(이 파일의 다른 응답도 같음).
 */
data class TossPrice(
    val symbol: String = "",
    val timestamp: String? = null,
    val lastPrice: BigDecimal? = null,
    val currency: String = "",
)

data class TossCandles(val candles: List<TossCandle> = emptyList(), val nextBefore: String? = null)

data class TossCandle(
    val timestamp: String = "",
    val openPrice: BigDecimal? = null,
    val highPrice: BigDecimal? = null,
    val lowPrice: BigDecimal? = null,
    val closePrice: BigDecimal? = null,
    val volume: BigDecimal? = null,
    val currency: String = "",
)

data class TossExchangeRate(
    val baseCurrency: String = "",
    val quoteCurrency: String = "",
    val rate: BigDecimal? = null,
    val validFrom: String = "",
    val validUntil: String = "",
)

data class TossSession(
    val startTime: String = "",
    val endTime: String = "",
    val singlePriceAuctionStartTime: String? = null,
    val singlePriceAuctionEndTime: String? = null,
)

data class TossKrSessions(
    val preMarket: TossSession? = null,
    val regularMarket: TossSession? = null,
    val afterMarket: TossSession? = null,
)

data class TossKrDay(val date: String = "", val integrated: TossKrSessions? = null)

data class TossKrCalendar(val today: TossKrDay = TossKrDay())

data class TossUsDay(
    val date: String = "",
    val dayMarket: TossSession? = null,
    val preMarket: TossSession? = null,
    val regularMarket: TossSession? = null,
    val afterMarket: TossSession? = null,
)

data class TossUsCalendar(val today: TossUsDay = TossUsDay())

data class TossOrderbook(
    val timestamp: String? = null,
    val currency: String = "",
    val asks: List<TossOrderbookEntry> = emptyList(),
    val bids: List<TossOrderbookEntry> = emptyList(),
)

data class TossOrderbookEntry(
    val price: BigDecimal? = null,
    val volume: BigDecimal? = null,
)

data class TossListedStock(
    val symbol: String = "",
    val name: String = "",
    val securityType: String = "",
    val isCommonShare: Boolean = false,
    val isinCode: String = "",
)

data class TossStockInfo(
    val symbol: String = "",
    val name: String = "",
    val englishName: String = "",
    val isinCode: String = "",
    val market: String = "",
    val securityType: String = "",
    val isCommonShare: Boolean = false,
    val status: String = "",
    val currency: String = "",
    val listDate: String? = null,
    val delistDate: String? = null,
    val sharesOutstanding: BigDecimal? = null,
    val leverageFactor: BigDecimal? = null,
    val koreanMarketDetail: TossKrMarketDetail? = null,
)

// 필수 필드가 빠지면 거래 가능으로 오인하지 않도록 null로 받아 어댑터가 걸러냄
data class TossKrMarketDetail(
    val liquidationTrading: Boolean? = null,
    val nxtSupported: Boolean? = null,
    val krxTradingSuspended: Boolean? = null,
    val nxtTradingSuspended: Boolean? = null,
)

data class TossStockWarning(
    val warningType: String = "",
    val startDate: String? = null,
    val endDate: String? = null,
)

data class TossPriceLimits(
    val timestamp: String = "",
    val upperLimitPrice: BigDecimal? = null,
    val lowerLimitPrice: BigDecimal? = null,
    val currency: String = "",
)

data class TossRankings(
    val rankedAt: String? = null,
    val rankings: List<TossRankingItem> = emptyList(),
)

data class TossRankingItem(
    val rank: Int = 0,
    val symbol: String = "",
    val currency: String = "",
    val price: TossRankingPrice = TossRankingPrice(),
    val tradingVolume: BigDecimal? = null,
    val tradingAmount: BigDecimal? = null,
)

data class TossRankingPrice(
    val lastPrice: BigDecimal? = null,
    val basePrice: BigDecimal? = null,
    val changeRate: BigDecimal? = null,
)

data class TossIndicatorPrice(
    val symbol: String = "",
    val timestamp: String? = null,
    val lastPrice: BigDecimal? = null,
)

data class TossIndicatorCandles(
    val candles: List<TossIndicatorCandle> = emptyList(),
    val nextBefore: String? = null,
)

/** 지표 봉에는 통화가 없음(포인트·수익률). */
data class TossIndicatorCandle(val timestamp: String = "", val closePrice: BigDecimal? = null)

/**
 * 수급 네 종류가 함께 쓰는 틀.
 * 기록은 날짜가 늦은 순임.
 */
data class TossTrendRecords<T>(val records: List<T> = emptyList())

data class TossTradingVolume(val netBuyVolume: BigDecimal? = null)

data class TossForeignerHolding(val holdingRate: BigDecimal? = null)

/** 당일 잠정 기록은 `individual`·`foreignerHolding`이 null임. */
data class TossInvestorTradingRecord(
    val date: String = "",
    val individual: TossTradingVolume? = null,
    val foreigner: TossTradingVolume? = null,
    val institution: TossTradingVolume? = null,
    val foreignerHolding: TossForeignerHolding? = null,
)

data class TossShortSellingRecord(
    val date: String = "",
    val shortSellingVolumeRate: BigDecimal? = null,
)

data class TossCreditDetail(
    val balanceQuantity: BigDecimal? = null,
    val balanceRate: BigDecimal? = null,
)

data class TossCreditTradeRecord(val date: String = "", val marginLoan: TossCreditDetail? = null)

data class TossProgramTradeRecord(
    val date: String = "",
    val arbitrage: TossTradingVolume? = null,
    val nonArbitrage: TossTradingVolume? = null,
)
