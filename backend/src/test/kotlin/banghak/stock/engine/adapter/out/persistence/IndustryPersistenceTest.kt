package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.knowledge.KrCorp
import banghak.stock.core.domain.market.IndustryQuote
import banghak.stock.core.domain.market.KrxStockDaily
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.CorpDirectoryStorePort
import banghak.stock.core.port.CorpIndustryStorePort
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

/** 법인의 업종 코드가 SQLite에 남고, 산업군의 종목 값을 법인 표와 일별 시세의 조인으로 읽음. */
class IndustryPersistenceTest : EngineDatabaseTest() {
    @Autowired private lateinit var store: CorpIndustryStorePort
    @Autowired private lateinit var directory: CorpDirectoryStorePort
    @Autowired private lateinit var prices: KrxDailyStorePort
    @Autowired private lateinit var engineWriteDataSource: HikariDataSource

    private val write by lazy { JdbcTemplate(engineWriteDataSource) }
    private val at = Instant.parse("2026-12-03T00:00:00Z")
    private val day = LocalDate.of(2026, 12, 2)
    private val samsung = Symbol(Market.KR, "005930")
    private val hynix = Symbol(Market.KR, "000660")
    private val kb = Symbol(Market.KR, "105560")

    @BeforeEach
    fun seed() {
        listOf("dart_corp", "krx_daily_price").forEach { write.update("delete from $it") }
        directory.replace(
            listOf(
                KrCorp("00126380", samsung, "삼성전자(주)", "SAMSUNG"),
                KrCorp("00164779", hynix, "에스케이하이닉스(주)", "SK HYNIX"),
                KrCorp("00688996", kb, "KB금융지주", "KB"),
            ),
            at,
        )
    }

    @Test
    @DisplayName("업종 코드를 받지 않은 법인만 골라 주고, 저장하면 종목으로 찾을 수 있으며 업종이 없는 법인은 다시 고르지 않음")
    fun savesIndustryCodes() {
        assertThat(store.corpsWithoutIndustry(2)).containsExactly("00126380", "00164779")

        store.saveIndustry("00126380", "264", at)
        store.saveIndustry("00164779", "", at)

        assertThat(store.corpsWithoutIndustry(10)).containsExactly("00688996")
        assertThat(store.industryCodeOf(samsung)).isEqualTo("264")
        assertThat(store.industryCodeOf(hynix)).isNull()
        assertThat(store.industryCodeOf(kb)).isNull()
        assertThat(store.industryCodeOf(Symbol(Market.US, "AAPL"))).isNull()
        // 업종만 고치고 고유번호 대응의 갱신 시각은 그대로 둠
        assertThat(directory.lastSyncedAt()).isEqualTo(at)
    }

    @Test
    @DisplayName("산업군의 종목 값은 업종 코드가 그 중분류로 시작하는 법인의 그날 종가·시가총액이고, 값이 없는 종목은 뺌")
    fun readsQuotesOfDivision() {
        store.saveIndustry("00126380", "264", at)
        store.saveIndustry("00164779", "261", at)
        store.saveIndustry("00688996", "64992", at)
        prices.saveStocks(
            listOf(
                daily("005930", day, "192000", "1146000000000000"),
                daily("000660", day, "540000", null),
                daily("105560", day, "130000", "50000000000000"),
                daily("005930", day.minusDays(1), "190000", "1134000000000000"),
            ),
            at,
        )

        assertThat(store.quotesOf("26", day))
            .containsExactly(
                IndustryQuote(samsung, "264", BigDecimal("192000"), BigDecimal("1146000000000000"))
            )
        assertThat(store.quotesOf("64", day).map { it.symbol }).containsExactly(kb)
        assertThat(store.quotesOf("26", day.minusDays(5))).isEmpty()
        assertThat(store.recentTradingDays(5)).containsExactly(day, day.minusDays(1))
        assertThat(store.recentTradingDays(1)).containsExactly(day)
    }

    private fun daily(code: String, on: LocalDate, close: String, marketCap: String?) =
        KrxStockDaily(
            code,
            on,
            null,
            null,
            null,
            BigDecimal(close),
            null,
            null,
            marketCap?.let(::BigDecimal),
            null,
        )
}
