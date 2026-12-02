package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.pension.PensionHolding
import banghak.stock.core.domain.pension.PensionHoldingsDiff
import banghak.stock.core.domain.pension.PensionHoldingsSnapshot
import banghak.stock.core.domain.pension.PensionSource
import banghak.stock.core.port.PensionHoldingsChange
import banghak.stock.core.port.PensionHoldingsStorePort
import banghak.stock.engine.adapter.out.persistence.converter.InstantTextConverter
import banghak.stock.shared.config.RuntimeProfiles
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.Field
import org.jooq.Record
import org.jooq.impl.DSL
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper

/**
 * 국민연금 보유 자료를 저장함.
 * 종목 줄은 한 자료에 수백 건이라 jOOQ로 한꺼번에 넣음.
 * 묶음 식별자는 자료 식별자와 내용 해시에서 정해지므로 같은 자료를 다시 저장해도 겹치지 않음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class JooqPensionHoldingsStore(private val dsl: DSLContext) : PensionHoldingsStorePort {
    private val json = JsonMapper.builder().build()

    @Transactional(readOnly = true)
    override fun knownDatasetIds(source: PensionSource): Set<String> =
        dsl.select(DATASET_ID).from(DATASET).where(SOURCE.eq(source.name)).fetch(DATASET_ID).toSet()

    @Transactional(readOnly = true)
    override fun current(source: PensionSource): PensionHoldingsSnapshot? =
        latestCurrent(SOURCE.eq(source.name))

    @Transactional(readOnly = true)
    override fun previousFor(dataset: PensionDataset): PensionHoldingsSnapshot? {
        val sameSource = SOURCE.eq(dataset.source.name).and(DATASET_KEY.ne(dataset.datasetId))
        val asOf = dataset.asOf.toString()
        // 같은 기준일에서는 이 자료보다 늦게 공개된 판본을 앞선 자료로 치지 않음
        val notLater = PUBLISHED_AT.le(dataset.publishedOn.toString())
        return latestCurrent(sameSource.and(AS_OF.eq(asOf)).and(notLater))
            ?: latestCurrent(sameSource.and(AS_OF.lt(asOf)))
    }

    @Transactional
    override fun saveBaseline(snapshots: List<PensionHoldingsSnapshot>) {
        snapshots.forEach { save(it, null) }
    }

    @Transactional
    override fun save(snapshot: PensionHoldingsSnapshot, change: PensionHoldingsChange?) {
        val snapshotId = "${snapshot.dataset.datasetId}:${snapshot.contentHash.take(HASH_CHARS)}"
        if (dsl.fetchExists(dsl.selectOne().from(SNAPSHOT).where(SNAPSHOT_ID.eq(snapshotId))))
            return
        insertDataset(snapshot)
        insertSnapshot(snapshotId, snapshot)
        if (replacesCurrentEdition(snapshot)) {
            retireEditionsOf(snapshot.dataset)
            markCurrent(snapshotId)
        }
        snapshot.holdings.chunked(ROWS_PER_STATEMENT).forEach { insertHoldings(snapshotId, it) }
        change?.let { insertChange(snapshotId, it) }
    }

    private fun latestCurrent(condition: Condition): PensionHoldingsSnapshot? {
        val row =
            dsl.select()
                .from(SNAPSHOT)
                .join(DATASET)
                .on(SNAPSHOT_DATASET_ID.eq(DATASET_KEY))
                .where(condition)
                .and(IS_CURRENT.eq(1))
                .orderBy(AS_OF.desc(), PUBLISHED_AT.desc(), FETCHED_AT.desc())
                .limit(1)
                .fetchOne() ?: return null
        return PensionHoldingsSnapshot(
            datasetOf(row),
            holdingsOf(row.get(SNAPSHOT_ID)),
            Instant.parse(row.get(FETCHED_AT)),
        )
    }

    private fun insertDataset(snapshot: PensionHoldingsSnapshot) {
        val dataset = snapshot.dataset
        dsl.insertInto(
                DATASET,
                DATASET_ID,
                SOURCE,
                AS_OF,
                TITLE,
                AMENDMENT,
                PUBLISHED_AT,
                FIRST_SEEN_AT,
            )
            .values(
                dataset.datasetId,
                dataset.source.name,
                dataset.asOf.toString(),
                dataset.title,
                if (dataset.isAmendment) 1 else 0,
                dataset.publishedOn.toString(),
                text(snapshot.fetchedAt),
            )
            .onConflictDoNothing()
            .execute()
    }

    // 종목을 더하기만 하는 정정은 보유 전체가 아니므로 유효한 자료가 되지 않음.
    // 뒤늦게 찾은 옛 판본도 이미 저장된 더 늦은 판본을 밀어내지 않음.
    private fun replacesCurrentEdition(snapshot: PensionHoldingsSnapshot): Boolean =
        !snapshot.isPartial && !hasLaterCurrentEdition(snapshot.dataset)

    // 판본의 앞뒤는 저장한 순서가 아니라 공개일로 가리고, 공개일이 같으면 정정 보고서를 뒤로 봄
    private fun hasLaterCurrentEdition(dataset: PensionDataset): Boolean {
        val publishedOn = dataset.publishedOn.toString()
        val amendment = if (dataset.isAmendment) 1 else 0
        val isLater =
            PUBLISHED_AT.gt(publishedOn)
                .or(PUBLISHED_AT.eq(publishedOn).and(AMENDMENT.gt(amendment)))
        return dsl.fetchExists(
            dsl.selectOne()
                .from(SNAPSHOT)
                .join(DATASET)
                .on(SNAPSHOT_DATASET_ID.eq(DATASET_KEY))
                .where(SOURCE.eq(dataset.source.name))
                .and(AS_OF.eq(dataset.asOf.toString()))
                .and(DATASET_KEY.ne(dataset.datasetId))
                .and(IS_CURRENT.eq(1))
                .and(isLater)
        )
    }

    private fun markCurrent(snapshotId: String) {
        dsl.update(SNAPSHOT).set(IS_CURRENT, 1).where(SNAPSHOT_ID.eq(snapshotId)).execute()
    }

    // 같은 출처·같은 기준일의 앞선 묶음은 정정으로 대체된 지난 판본이 됨
    private fun retireEditionsOf(dataset: PensionDataset) {
        dsl.update(SNAPSHOT)
            .set(IS_CURRENT, 0)
            .where(
                SNAPSHOT_DATASET_ID.`in`(
                    dsl.select(DATASET_ID)
                        .from(DATASET)
                        .where(SOURCE.eq(dataset.source.name))
                        .and(AS_OF.eq(dataset.asOf.toString()))
                )
            )
            .execute()
    }

    private fun insertSnapshot(snapshotId: String, snapshot: PensionHoldingsSnapshot) {
        val total = snapshot.totalValuation
        dsl.insertInto(
                SNAPSHOT,
                SNAPSHOT_ID,
                SNAPSHOT_DATASET_ID,
                CONTENT_HASH,
                FETCHED_AT,
                ROW_COUNT,
                TOTAL_AMOUNT,
                TOTAL_CURRENCY,
                IS_CURRENT,
            )
            .values(
                snapshotId,
                snapshot.dataset.datasetId,
                snapshot.contentHash,
                text(snapshot.fetchedAt),
                snapshot.holdings.size,
                total?.amount?.toPlainString(),
                total?.currency?.name,
                0,
            )
            .execute()
    }

    private fun insertHoldings(snapshotId: String, holdings: List<PensionHolding>) {
        var insert =
            dsl.insertInto(
                HOLDING,
                HOLDING_SNAPSHOT_ID,
                RANK,
                COMPANY_NAME,
                COMPANY_KEY,
                CUSIP,
                SHARES,
                VALUATION_AMOUNT,
                VALUATION_CURRENCY,
                WEIGHT,
                STAKE,
            )
        holdings.forEach {
            insert =
                insert.values(
                    snapshotId,
                    it.rank,
                    it.companyName,
                    it.key,
                    it.cusip,
                    it.shares?.toPlainString(),
                    it.valuation.amount.toPlainString(),
                    it.valuation.currency.name,
                    it.weight?.ratio?.toPlainString(),
                    it.stake?.ratio?.toPlainString(),
                )
        }
        insert.execute()
    }

    private fun insertChange(snapshotId: String, change: PensionHoldingsChange) {
        dsl.insertInto(
                CHANGE,
                CHANGE_ID,
                PREV_DATASET_ID,
                NEW_SNAPSHOT_ID,
                KIND,
                DETECTED_AT,
                SUMMARY_JSON,
            )
            .values(
                "chg:$snapshotId",
                change.previousDatasetId,
                snapshotId,
                change.kind.name,
                text(change.detectedAt),
                change.diff?.let { json.writeValueAsString(summaryOf(it)) },
            )
            .execute()
    }

    private fun summaryOf(diff: PensionHoldingsDiff): Map<String, Any?> =
        mapOf(
            "added" to diff.added.map { it.companyName },
            "removed" to diff.removed.map { it.companyName },
            "topMovers" to
                diff.topMovers.map {
                    mapOf(
                        "companyName" to it.after.companyName,
                        "sharesChange" to it.sharesChange?.toPlainString(),
                    )
                },
            "totalBefore" to diff.totalBefore?.amount?.toPlainString(),
            "totalAfter" to diff.totalAfter?.amount?.toPlainString(),
            "currency" to (diff.totalAfter ?: diff.totalBefore)?.currency?.name,
        )

    private fun datasetOf(row: Record) =
        PensionDataset(
            source = PensionSource.valueOf(row.get(SOURCE)),
            datasetId = row.get(DATASET_KEY),
            asOf = LocalDate.parse(row.get(AS_OF)),
            publishedOn = LocalDate.parse(row.get(PUBLISHED_AT)),
            title = row.get(TITLE),
            isAmendment = row.get(AMENDMENT) == 1,
        )

    private fun holdingsOf(snapshotId: String): List<PensionHolding> =
        dsl.select()
            .from(HOLDING)
            .where(HOLDING_SNAPSHOT_ID.eq(snapshotId))
            .orderBy(RANK)
            .fetch()
            .map { row ->
                PensionHolding(
                    rank = row.get(RANK),
                    companyName = row.get(COMPANY_NAME),
                    cusip = row.get(CUSIP),
                    shares = row.get(SHARES)?.let(::BigDecimal),
                    valuation =
                        Money(
                            BigDecimal(row.get(VALUATION_AMOUNT)),
                            Currency.valueOf(row.get(VALUATION_CURRENCY)),
                        ),
                    weight = row.get(WEIGHT)?.let(Percent::ofRatio),
                    stake = row.get(STAKE)?.let(Percent::ofRatio),
                )
            }

    private fun text(at: Instant): String = InstantTextConverter.FORMAT.format(at)

    companion object {
        private const val ROWS_PER_STATEMENT = 500
        private const val HASH_CHARS = 16
        private val DATASET = DSL.table("pension_dataset")
        private val SNAPSHOT = DSL.table("pension_holdings_snapshot")
        private val HOLDING = DSL.table("pension_holding")
        private val CHANGE = DSL.table("pension_holdings_change")
        private val DATASET_ID = text("dataset_id")
        private val DATASET_KEY = text("pension_dataset", "dataset_id")
        private val SOURCE = text("source")
        private val AS_OF = text("as_of")
        private val TITLE = text("title")
        private val AMENDMENT = number("amendment")
        private val PUBLISHED_AT = text("published_at")
        private val FIRST_SEEN_AT = text("first_seen_at")
        private val SNAPSHOT_ID = text("pension_holdings_snapshot", "snapshot_id")
        private val SNAPSHOT_DATASET_ID = text("pension_holdings_snapshot", "dataset_id")
        private val CONTENT_HASH = text("content_hash")
        private val FETCHED_AT = text("fetched_at")
        private val ROW_COUNT = number("row_count")
        private val TOTAL_AMOUNT = text("total_valuation_amount")
        private val TOTAL_CURRENCY = text("total_valuation_currency")
        private val IS_CURRENT = number("is_current")
        private val HOLDING_SNAPSHOT_ID = text("pension_holding", "snapshot_id")
        private val RANK = number("rank")
        private val COMPANY_NAME = text("company_name")
        private val COMPANY_KEY = text("company_key")
        private val CUSIP = text("cusip")
        private val SHARES = text("shares")
        private val VALUATION_AMOUNT = text("valuation_amount")
        private val VALUATION_CURRENCY = text("valuation_currency")
        private val WEIGHT = text("weight_ratio")
        private val STAKE = text("stake_ratio")
        private val CHANGE_ID = text("change_id")
        private val PREV_DATASET_ID = text("prev_dataset_id")
        private val NEW_SNAPSHOT_ID = text("new_snapshot_id")
        private val KIND = text("kind")
        private val DETECTED_AT = text("detected_at")
        private val SUMMARY_JSON = text("summary_json")

        private fun text(vararg name: String): Field<String> =
            DSL.field(DSL.name(*name), String::class.java)

        private fun number(name: String): Field<Int> = DSL.field(DSL.name(name), Int::class.java)
    }
}
