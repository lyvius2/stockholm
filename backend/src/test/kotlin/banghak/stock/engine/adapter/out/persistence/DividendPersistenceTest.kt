package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.market.DividendAmount
import banghak.stock.core.domain.market.DividendDecision
import banghak.stock.core.domain.market.DividendKind
import banghak.stock.core.domain.market.KrxStockDaily
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.port.DividendStorePort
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

/** 배당 결정이 SQLite에 그대로 남고, 배당 계산에 쓰는 종가를 종목·기간으로 읽음. */
class DividendPersistenceTest : EngineDatabaseTest() {
    @Autowired private lateinit var store: DividendStorePort
    @Autowired private lateinit var prices: KrxDailyStorePort
    @Autowired private lateinit var engineWriteDataSource: HikariDataSource

    private val write by lazy { JdbcTemplate(engineWriteDataSource) }
    private val at = Instant.parse("2026-12-03T00:00:00Z")

    @BeforeEach
    fun clearTables() {
        listOf("kr_dividend_decision", "krx_daily_price").forEach {
            write.update("delete from $it")
        }
    }

    @Test
    @DisplayName("읽은 결정과 읽지 못한 결정을 법인별로 접수번호 순서로 돌려주고, 같은 접수번호를 다시 저장해도 처음 값이 남음")
    fun savesDecisionsPerCorp() {
        val quarterly =
            DividendDecision(
                receiptNo = "20261029800001",
                receivedOn = LocalDate.of(2026, 10, 29),
                kind = DividendKind.QUARTERLY,
                recordDate = LocalDate.of(2026, 9, 30),
                payableOn = LocalDate.of(2026, 11, 27),
                commonPerShare = DividendAmount(BigDecimal("361"), Currency.KRW),
                preferredPerShare = DividendAmount(BigDecimal("362.5"), Currency.KRW),
            )
        val unreadable =
            quarterly.copy(
                receiptNo = "20260129800001",
                kind = DividendKind.OTHER,
                recordDate = null,
                payableOn = null,
                commonPerShare = null,
                preferredPerShare = null,
            )
        store.save("00126380", quarterly, at)
        store.save("00126380", unreadable, at)
        store.save(
            "00126380",
            quarterly.copy(commonPerShare = DividendAmount(BigDecimal("999"), Currency.KRW)),
            at,
        )
        store.save("00164779", quarterly.copy(receiptNo = "20261029800002"), at)

        assertThat(store.decisionsOf("00126380")).containsExactly(unreadable, quarterly)
        assertThat(store.decisionsOf("00000000")).isEmpty()
    }

    @Test
    @DisplayName("종가는 그 종목의 기간 안 거래일만 날짜 순서로 주고, 종가가 없는 날은 뺌")
    fun readsClosesOfOneStock() {
        val day = LocalDate.of(2025, 12, 29)
        prices.saveStocks(
            listOf(
                daily("005930", day, "53400"),
                daily("005930", day.plusDays(1), "53500"),
                daily("005930", day.plusDays(2), null),
                daily("005930", day.plusDays(10), "60000"),
                daily("000660", day, "170000"),
            ),
            at,
        )

        val closes = prices.stockCloses("005930", day, day.plusDays(5))

        assertThat(closes)
            .containsExactly(
                java.util.Map.entry(day, BigDecimal("53400")),
                java.util.Map.entry(day.plusDays(1), BigDecimal("53500")),
            )
    }

    private fun daily(code: String, day: LocalDate, close: String?) =
        KrxStockDaily(code, day, null, null, null, close?.let(::BigDecimal), null, null, null, null)
}
