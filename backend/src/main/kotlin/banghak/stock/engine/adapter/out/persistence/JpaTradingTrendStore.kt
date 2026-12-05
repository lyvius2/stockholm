package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.market.InvestorGroup
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.market.TradingTrendDay
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.port.TradingTrendStorePort
import banghak.stock.engine.adapter.out.persistence.entity.SentimentSnapshotEntity
import banghak.stock.engine.adapter.out.persistence.entity.SymbolDateKey
import banghak.stock.engine.adapter.out.persistence.repository.SentimentSnapshotRepository
import banghak.stock.shared.config.RuntimeProfiles
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper

/** 수급 기록을 종목·일자마다 한 행으로 두고, 값은 문자열 숫자의 JSON으로 저장함. */
@Component
@Profile(RuntimeProfiles.ENGINE)
class JpaTradingTrendStore(private val repository: SentimentSnapshotRepository) :
    TradingTrendStorePort {
    private val json = JsonMapper.builder().build()

    @Transactional
    override fun save(symbol: Symbol, days: List<TradingTrendDay>, fetchedAt: Instant) {
        days.forEach { day ->
            val key = SymbolDateKey(symbol.market.name, symbol.code, day.date.toString())
            val row = repository.findById(key).orElse(null)
            if (row == null) {
                repository.save(SentimentSnapshotEntity(key, encode(day), fetchedAt))
            } else {
                row.metricsJson = encode(day)
                row.fetchedAt = fetchedAt
            }
        }
    }

    @Transactional(readOnly = true)
    override fun recent(symbol: Symbol, limit: Int): List<TradingTrendDay> =
        repository.findRecent(symbol.market.name, symbol.code, Limit.of(limit)).map {
            decode(LocalDate.parse(it.key.snapshotDate), it.metricsJson)
        }

    private fun encode(day: TradingTrendDay): String =
        json.writeValueAsString(
            StoredMetrics(
                netBuy =
                    day.netBuy.map { (investor, volume) -> investor.name to text(volume) }.toMap(),
                foreignHoldingRate = day.foreignHoldingRate?.ratio?.let(::text),
                shortSellingRate = day.shortSellingRate?.ratio?.let(::text),
                marginBalance = day.marginBalance?.let(::text),
                marginBalanceRate = day.marginBalanceRate?.ratio?.let(::text),
                programNetBuy = day.programNetBuy?.let(::text),
            )
        )

    // 모르는 투자자 분류 이름은 버림(뒤 버전이 분류를 더한 뒤 앞 버전으로 되돌아온 경우)
    private fun decode(date: LocalDate, text: String): TradingTrendDay {
        val stored = json.readValue(text, StoredMetrics::class.java)
        return TradingTrendDay(
            date = date,
            netBuy =
                stored.netBuy
                    .mapNotNull { (name, volume) ->
                        InvestorGroup.entries
                            .firstOrNull { it.name == name }
                            ?.let { it to BigDecimal(volume) }
                    }
                    .toMap(),
            foreignHoldingRate = stored.foreignHoldingRate?.let(Percent::ofRatio),
            shortSellingRate = stored.shortSellingRate?.let(Percent::ofRatio),
            marginBalance = stored.marginBalance?.let(::BigDecimal),
            marginBalanceRate = stored.marginBalanceRate?.let(Percent::ofRatio),
            programNetBuy = stored.programNetBuy?.let(::BigDecimal),
        )
    }

    private fun text(value: BigDecimal): String = value.toPlainString()

    private data class StoredMetrics(
        val netBuy: Map<String, String> = emptyMap(),
        val foreignHoldingRate: String? = null,
        val shortSellingRate: String? = null,
        val marginBalance: String? = null,
        val marginBalanceRate: String? = null,
        val programNetBuy: String? = null,
    )
}
