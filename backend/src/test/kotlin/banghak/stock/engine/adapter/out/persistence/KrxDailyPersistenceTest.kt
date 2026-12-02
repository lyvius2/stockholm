package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.market.KrxEtfDaily
import banghak.stock.core.domain.market.KrxIndexDaily
import banghak.stock.core.domain.market.KrxStockDaily
import banghak.stock.core.port.KrxDailyStorePort
import banghak.stock.support.EngineDatabaseTest
import com.zaxxer.hikari.HikariDataSource
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate

/** 한국거래소 일별 확정치가 SQLite에 숫자 손실 없이 남고, 같은 날을 다시 저장하면 덮어씀. */
class KrxDailyPersistenceTest : EngineDatabaseTest() {
    @Autowired private lateinit var store: KrxDailyStorePort
    @Autowired private lateinit var engineWriteDataSource: HikariDataSource

    private val write by lazy { JdbcTemplate(engineWriteDataSource) }
    private val day = LocalDate.of(2025, 1, 2)
    private val at = Instant.parse("2025-01-03T00:00:00Z")

    @BeforeEach
    fun clearTables() {
        listOf("krx_daily_price", "krx_etf_daily", "krx_index_daily").forEach {
            write.update("delete from $it")
        }
    }

    @Test
    @DisplayName("주식 시세는 큰 수와 없는 값을 그대로 저장하고, 저장한 날을 알려 줌")
    fun stockPrices() {
        val row =
            KrxStockDaily(
                "005930",
                day,
                BigDecimal("53400"),
                null,
                BigDecimal("52700"),
                BigDecimal("53400"),
                BigDecimal("16630538"),
                BigDecimal("883112345600"),
                BigDecimal("318789485970000"),
                BigDecimal("5969782550"),
            )
        store.saveStocks(listOf(row, row.copy(code = "000660", day = day.plusDays(1))), at)
        store.saveStocks(listOf(row.copy(close = BigDecimal("53500"))), at.plusSeconds(60))

        assertThat(store.collectedDays(day, day.plusDays(5)))
            .containsExactlyInAnyOrder(day, day.plusDays(1))
        assertThat(store.collectedDays(day.plusDays(2), day.plusDays(5))).isEmpty()
        val saved = write.queryForMap("select * from krx_daily_price where code = '005930'")
        assertThat(saved)
            .containsEntry("close", "53500")
            .containsEntry("high", null)
            .containsEntry("mktcap", "318789485970000")
            .containsEntry("fetched_at", "2025-01-03T00:01:00.000Z")
    }

    @Test
    @DisplayName("ETF의 순자산가치 소수와 지수의 복합 키가 그대로 남음")
    fun etfAndIndex() {
        store.saveEtfs(
            listOf(
                KrxEtfDaily(
                    "466400",
                    day,
                    BigDecimal("107075"),
                    BigDecimal("107050.99"),
                    BigDecimal("113152900578"),
                    "크레딧 지수",
                    null,
                    BigDecimal("-0.06"),
                )
            ),
            at,
        )
        val index =
            KrxIndexDaily(
                "KOSPI",
                "코스피",
                day,
                null,
                null,
                null,
                BigDecimal("2398.94"),
                null,
                null,
                null,
            )
        store.saveIndexes(listOf(index, index.copy(name = "코스피 200")), at)

        assertThat(write.queryForMap("select nav, index_close, index_chg_rate from krx_etf_daily"))
            .containsEntry("nav", "107050.99")
            .containsEntry("index_close", null)
            .containsEntry("index_chg_rate", "-0.06")
        assertThat(
                write.queryForList(
                    "select idx_name from krx_index_daily order by idx_name",
                    String::class.java,
                )
            )
            .containsExactly("코스피", "코스피 200")
    }
}
