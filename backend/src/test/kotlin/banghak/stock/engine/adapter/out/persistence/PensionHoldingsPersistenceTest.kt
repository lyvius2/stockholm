package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.pension.PensionChangeKind
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.pension.PensionHolding
import banghak.stock.core.domain.pension.PensionHoldingsDiff
import banghak.stock.core.domain.pension.PensionHoldingsSnapshot
import banghak.stock.core.domain.pension.PensionSource
import banghak.stock.core.port.PensionHoldingsChange
import banghak.stock.core.port.PensionHoldingsStorePort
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

/** 국민연금 보유 자료가 SQLite에 설계대로 남음. */
class PensionHoldingsPersistenceTest : EngineDatabaseTest() {
    @Autowired private lateinit var store: PensionHoldingsStorePort
    @Autowired private lateinit var engineWriteDataSource: HikariDataSource

    private val write by lazy { JdbcTemplate(engineWriteDataSource) }
    private val at = Instant.parse("2026-11-13T00:00:00Z")
    private val june = dataset("q2", LocalDate.of(2026, 6, 30), LocalDate.of(2026, 8, 13))
    private val september = dataset("q3", LocalDate.of(2026, 9, 30), LocalDate.of(2026, 11, 12))

    @BeforeEach
    fun clearTables() {
        write.update("delete from pension_dataset")
    }

    @Test
    @DisplayName("저장한 자료는 종목 줄까지 그대로 읽히고, 지금 유효한 자료는 가장 최근 기준일의 것임")
    fun roundTripAndCurrent() {
        assertThat(store.current(PensionSource.EDGAR_13F)).isNull()
        val q2 = snapshot(june, "100")
        val q3 = snapshot(september, "150")
        store.save(q3, null)
        store.save(q2, null)
        store.save(q2, null)

        assertThat(store.knownDatasetIds(PensionSource.EDGAR_13F))
            .containsExactlyInAnyOrder("q2", "q3")
        assertThat(store.knownDatasetIds(PensionSource.ODCLOUD_ANNUAL)).isEmpty()
        assertThat(store.current(PensionSource.EDGAR_13F)).isEqualTo(q3)
        assertThat(store.previousFor(september.copy(datasetId = "q3a"))).isEqualTo(q3)
        assertThat(store.previousFor(september)).isEqualTo(q2)
        assertThat(store.previousFor(june)).isNull()
        assertThat(
                write.queryForList(
                    "select is_current from pension_holdings_snapshot",
                    Int::class.java,
                )
            )
            .containsExactly(1, 1)
        assertThat(count("pension_holdings_snapshot")).isEqualTo(2)
        assertThat(count("pension_holding")).isEqualTo(4)
    }

    @Test
    @DisplayName("같은 기준일의 정정 보고서를 저장하면 앞선 자료는 지난 판본이 되고, 변화 기록에 차이 요약이 남음")
    fun amendmentRetiresPreviousAndRecordsChange() {
        val original = snapshot(september, "150")
        val amended =
            snapshot(
                september.copy(
                    datasetId = "q3a",
                    isAmendment = true,
                    publishedOn = LocalDate.of(2026, 11, 20),
                ),
                "160",
            )
        store.save(original, null)
        store.save(
            amended,
            PensionHoldingsChange(
                PensionChangeKind.AMENDED,
                "q3",
                at,
                PensionHoldingsDiff.between(original, amended),
            ),
        )

        assertThat(store.current(PensionSource.EDGAR_13F)).isEqualTo(amended)
        assertThat(
                write.queryForList(
                    "select is_current from pension_holdings_snapshot order by dataset_id",
                    Int::class.java,
                )
            )
            .containsExactly(0, 1)
        val change =
            write.queryForMap(
                "select kind, prev_dataset_id, summary_json from pension_holdings_change"
            )
        assertThat(change).containsEntry("kind", "AMENDED").containsEntry("prev_dataset_id", "q3")
        assertThat(change["summary_json"].toString())
            .contains("\"companyName\":\"APPLE INC\"")
            .contains("\"totalAfter\"")
    }

    @Test
    @DisplayName("정정본을 저장한 뒤에 뒤늦게 찾은 원본을 저장해도 유효한 자료는 정정본으로 남고, 원본의 앞선 자료는 지난 분기임")
    fun lateOriginalDoesNotReplaceAmendment() {
        val q2 = snapshot(june, "100")
        val original = snapshot(september, "150")
        val amended =
            snapshot(
                september.copy(
                    datasetId = "q3a",
                    isAmendment = true,
                    publishedOn = LocalDate.of(2026, 11, 20),
                ),
                "160",
            )
        store.save(q2, null)
        store.save(amended, null)

        assertThat(store.previousFor(september)).isEqualTo(q2)
        store.save(original, null)

        assertThat(store.current(PensionSource.EDGAR_13F)).isEqualTo(amended)
        assertThat(store.knownDatasetIds(PensionSource.EDGAR_13F)).contains("q3")
    }

    @Test
    @DisplayName("공개일이 같은 원본과 정정본은 저장 순서와 관계없이 정정본이 유효한 자료임")
    fun sameDayAmendmentWinsRegardlessOfOrder() {
        val original = snapshot(september, "150")
        val amended = snapshot(september.copy(datasetId = "q3a", isAmendment = true), "160")
        store.save(amended, null)
        store.save(original, null)

        assertThat(store.current(PensionSource.EDGAR_13F)).isEqualTo(amended)
    }

    @Test
    @DisplayName("종목을 더하기만 하는 정정은 앞선 자료를 지난 판본으로 돌리지 않고 자신도 유효한 자료가 되지 않음")
    fun partialAmendmentKeepsOriginalCurrent() {
        val original = snapshot(september, "150")
        val addition =
            snapshot(september.copy(datasetId = "q3a", isAmendment = true), "5")
                .copy(isPartial = true)
        store.saveBaseline(listOf(original))
        store.save(addition, PensionHoldingsChange(PensionChangeKind.AMENDED, "q3", at, null))

        assertThat(store.current(PensionSource.EDGAR_13F)).isEqualTo(original)
        assertThat(store.knownDatasetIds(PensionSource.EDGAR_13F)).contains("q3a")
    }

    @Test
    @DisplayName("자료를 지우면 묶음·종목 줄·변화 기록이 함께 지워짐")
    fun cascade() {
        val q2 = snapshot(june, "100")
        store.save(q2, PensionHoldingsChange(PensionChangeKind.NEW_FILING, null, at, null))

        write.update("delete from pension_dataset where dataset_id = 'q2'")

        assertThat(
                count("pension_holdings_snapshot") +
                    count("pension_holding") +
                    count("pension_holdings_change")
            )
            .isZero()
    }

    private fun dataset(id: String, asOf: LocalDate, publishedOn: LocalDate) =
        PensionDataset(PensionSource.EDGAR_13F, id, asOf, publishedOn, "13F-HR")

    private fun snapshot(dataset: PensionDataset, appleShares: String) =
        PensionHoldingsSnapshot(
            dataset,
            listOf(
                PensionHolding(
                    1,
                    "APPLE INC",
                    "037833100",
                    BigDecimal(appleShares),
                    Money.of("1000000000", Currency.USD),
                ),
                PensionHolding(2, "SOME BOND", "111111111", null, Money.of("5000", Currency.USD)),
            ),
            at,
        )

    private fun count(table: String): Int =
        write.queryForObject("select count(*) from $table", Int::class.java) ?: 0
}
