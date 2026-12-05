package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.market.InvestorGroup
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.market.TradingTrendDay
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.port.TradingTrendStorePort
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

/** 수급 기록이 종목·일자마다 한 행으로 남고, 비어 있던 값과 음수 수량이 그대로 되살아남. */
class TradingTrendPersistenceTest : EngineDatabaseTest() {
    @Autowired private lateinit var store: TradingTrendStorePort
    @Autowired private lateinit var engineWriteDataSource: HikariDataSource

    private val write by lazy { JdbcTemplate(engineWriteDataSource) }
    private val at = Instant.parse("2026-12-05T01:00:00Z")
    private val samsung = Symbol(Market.KR, "005930")
    private val hynix = Symbol(Market.KR, "000660")
    private val friday = LocalDate.of(2026, 12, 4)

    @BeforeEach
    fun clearTable() {
        write.update("delete from sentiment_snapshot")
    }

    @Test
    @DisplayName("저장한 기록을 같은 값으로 최신순으로 읽고, 건수 제한과 종목 구분을 지킴")
    fun roundTripsNewestFirst() {
        val full =
            TradingTrendDay(
                friday,
                mapOf(
                    InvestorGroup.INDIVIDUAL to BigDecimal("714660"),
                    InvestorGroup.FOREIGNER to BigDecimal("-2262327"),
                    InvestorGroup.INSTITUTION to BigDecimal("1753183"),
                ),
                Percent.ofRatio("0.4602"),
                Percent.ofRatio("0.02224"),
                BigDecimal("16461765"),
                Percent.ofRatio("0.0027"),
                BigDecimal("-963395"),
            )
        val bare = TradingTrendDay(friday.minusDays(1))
        store.save(samsung, listOf(bare, full), at)
        store.save(hynix, listOf(TradingTrendDay(friday.plusDays(3))), at)

        assertThat(store.recent(samsung, 10)).containsExactly(full, bare)
        assertThat(store.recent(samsung, 1)).containsExactly(full)
        assertThat(store.recent(hynix, 10).map { it.date }).containsExactly(friday.plusDays(3))
    }

    @Test
    @DisplayName("같은 종목·날짜를 다시 저장하면 행을 더하지 않고 새 값과 받은 시각으로 바꿈")
    fun overwritesSameDay() {
        val provisional = TradingTrendDay(friday, mapOf(InvestorGroup.FOREIGNER to BigDecimal("5")))
        val confirmed =
            provisional.copy(
                netBuy = InvestorGroup.entries.associateWith { BigDecimal("7") },
                programNetBuy = BigDecimal("3"),
            )
        store.save(samsung, listOf(provisional), at)
        store.save(samsung, listOf(confirmed), at.plusSeconds(600))

        assertThat(store.recent(samsung, 10)).containsExactly(confirmed)
        assertThat(
                write.queryForObject(
                    "select fetched_at from sentiment_snapshot where code = '005930'",
                    String::class.java,
                )
            )
            .startsWith("2026-12-05T01:10:00")
    }
}
