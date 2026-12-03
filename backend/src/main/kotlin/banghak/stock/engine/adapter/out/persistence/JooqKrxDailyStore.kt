package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.market.KrxEtfDaily
import banghak.stock.core.domain.market.KrxIndexDaily
import banghak.stock.core.domain.market.KrxStockDaily
import banghak.stock.core.port.KrxDailyStorePort
import banghak.stock.engine.adapter.out.persistence.converter.InstantTextConverter
import banghak.stock.shared.config.RuntimeProfiles
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.NavigableMap
import java.util.TreeMap
import org.jooq.DSLContext
import org.jooq.Field
import org.jooq.Table
import org.jooq.impl.DSL
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * 한국거래소 일별 확정치를 jOOQ 일괄 upsert로 저장함.
 * 같은 날을 다시 받으면 새 값으로 덮어씀(거래소가 값을 고쳐 다시 내는 경우).
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class JooqKrxDailyStore(private val dsl: DSLContext) : KrxDailyStorePort {
    @Transactional
    override fun saveStocks(rows: List<KrxStockDaily>, at: Instant) =
        upsert(STOCK_TABLE, STOCK_KEYS, STOCK_VALUES, at, rows) {
            listOf(it.code, it.day.toString()) +
                listOf(
                        it.open,
                        it.high,
                        it.low,
                        it.close,
                        it.volume,
                        it.tradedValue,
                        it.marketCap,
                        it.listedShares,
                    )
                    .map(::plain)
        }

    @Transactional
    override fun saveEtfs(rows: List<KrxEtfDaily>, at: Instant) =
        upsert(ETF_TABLE, STOCK_KEYS, ETF_VALUES, at, rows) {
            listOf(
                it.code,
                it.day.toString(),
                plain(it.close),
                plain(it.nav),
                plain(it.netAssets),
                it.indexName,
                plain(it.indexClose),
                plain(it.indexChangeRate),
            )
        }

    @Transactional
    override fun saveIndexes(rows: List<KrxIndexDaily>, at: Instant) =
        upsert(INDEX_TABLE, INDEX_KEYS, INDEX_VALUES, at, rows) {
            listOf(it.indexClass, it.name, it.day.toString()) +
                listOf(it.open, it.high, it.low, it.close, it.volume, it.tradedValue, it.marketCap)
                    .map(::plain)
        }

    @Transactional(readOnly = true)
    override fun collectedDays(from: LocalDate, to: LocalDate): Set<LocalDate> =
        dsl.selectDistinct(BAS_DD)
            .from(STOCK_TABLE)
            .where(BAS_DD.between(from.toString(), to.toString()))
            .fetch(BAS_DD)
            .map(LocalDate::parse)
            .toSet()

    @Transactional(readOnly = true)
    override fun stockCloses(
        code: String,
        from: LocalDate,
        to: LocalDate,
    ): NavigableMap<LocalDate, BigDecimal> =
        dsl.select(BAS_DD, CLOSE)
            .from(STOCK_TABLE)
            .where(CODE.eq(code))
            .and(BAS_DD.between(from.toString(), to.toString()))
            .and(CLOSE.isNotNull)
            .fetch()
            .associateTo(TreeMap()) { LocalDate.parse(it.value1()) to BigDecimal(it.value2()) }

    private fun <T> upsert(
        table: Table<*>,
        keys: List<Field<String>>,
        values: List<Field<String>>,
        at: Instant,
        rows: List<T>,
        cells: (T) -> List<String?>,
    ) {
        val columns = keys + values + FETCHED_AT
        rows.chunked(ROWS_PER_STATEMENT).forEach { chunk ->
            var insert = dsl.insertInto(table, columns)
            chunk.forEach { insert = insert.values(cells(it) + text(at)) }
            val update =
                insert.onConflict(keys).doUpdate().set(FETCHED_AT, DSL.excluded(FETCHED_AT))
            values.fold(update) { step, column -> step.set(column, DSL.excluded(column)) }.execute()
        }
    }

    // 지수 표기(1E+3) 없이 숫자 그대로 적음
    private fun plain(value: BigDecimal?): String? = value?.toPlainString()

    private fun text(at: Instant): String = InstantTextConverter.FORMAT.format(at)

    companion object {
        // 행마다 열이 많아야 11개라 SQLite 바인드 변수 한도(32766) 안에서 넉넉히 끊음
        private const val ROWS_PER_STATEMENT = 500
        private val STOCK_TABLE = DSL.table("krx_daily_price")
        private val ETF_TABLE = DSL.table("krx_etf_daily")
        private val INDEX_TABLE = DSL.table("krx_index_daily")
        private val BAS_DD = column("bas_dd")
        private val FETCHED_AT = column("fetched_at")
        private val CODE = column("code")
        private val CLOSE = column("close")
        private val STOCK_KEYS = listOf(CODE, BAS_DD)
        private val STOCK_VALUES =
            listOf("open", "high", "low", "close", "volume", "value", "mktcap", "list_shrs")
                .map(::column)
        private val ETF_VALUES =
            listOf("close", "nav", "net_assets", "index_name", "index_close", "index_chg_rate")
                .map(::column)
        private val INDEX_KEYS = listOf(column("idx_class"), column("idx_name"), BAS_DD)
        private val INDEX_VALUES =
            listOf("open", "high", "low", "close", "volume", "value", "mktcap").map(::column)

        private fun column(name: String): Field<String> =
            DSL.field(DSL.name(name), String::class.java)
    }
}
