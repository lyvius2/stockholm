package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.knowledge.UsCompany
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.UsCompanyDirectoryStorePort
import banghak.stock.engine.adapter.out.persistence.converter.InstantTextConverter
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Instant
import org.jooq.DSLContext
import org.jooq.Field
import org.jooq.impl.DSL
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * 티커와 CIK 대응을 jOOQ 일괄 upsert로 저장함.
 * 회사 표(`edgar_entity`)는 이름만 채우고, 제출 목록이 채울 열(업종 코드·회계연도 끝)은 건드리지 않음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class JooqUsCompanyDirectoryStore(private val dsl: DSLContext) : UsCompanyDirectoryStorePort {
    @Transactional
    override fun replace(companies: List<UsCompany>, at: Instant) {
        companies.chunked(ROWS_PER_STATEMENT).forEach { chunk ->
            upsertTickers(chunk, at)
            upsertEntities(chunk.distinctBy { it.cik }, at)
        }
        // 이번 목록에 없던 티커는 방금 시각으로 갱신되지 않았으므로 지움
        dsl.deleteFrom(TICKER).where(UPDATED_AT.lt(text(at))).execute()
    }

    @Transactional(readOnly = true)
    override fun cikOf(symbol: Symbol): String? =
        if (symbol.market != Market.US) null
        else dsl.select(CIK).from(TICKER).where(CODE.eq(symbol.code)).fetchOne(CIK)

    @Transactional(readOnly = true)
    override fun lastSyncedAt(): Instant? =
        dsl.select(DSL.max(UPDATED_AT))
            .from(TICKER)
            .fetchOne(0, String::class.java)
            ?.let(Instant::parse)

    private fun upsertTickers(companies: List<UsCompany>, at: Instant) {
        var insert = dsl.insertInto(TICKER, CODE, CIK, UPDATED_AT)
        companies.forEach { insert = insert.values(it.symbol.code, it.cik, text(at)) }
        insert
            .onConflict(CODE)
            .doUpdate()
            .set(CIK, DSL.excluded(CIK))
            .set(UPDATED_AT, DSL.excluded(UPDATED_AT))
            .execute()
    }

    private fun upsertEntities(companies: List<UsCompany>, at: Instant) {
        var insert = dsl.insertInto(ENTITY, CIK, NAME, UPDATED_AT)
        companies.forEach { insert = insert.values(it.cik, it.name, text(at)) }
        insert
            .onConflict(CIK)
            .doUpdate()
            .set(NAME, DSL.excluded(NAME))
            .set(UPDATED_AT, DSL.excluded(UPDATED_AT))
            .execute()
    }

    private fun text(at: Instant): String = InstantTextConverter.FORMAT.format(at)

    companion object {
        private const val ROWS_PER_STATEMENT = 500
        private val TICKER = DSL.table("edgar_ticker")
        private val ENTITY = DSL.table("edgar_entity")
        private val CODE: Field<String> = DSL.field("code", String::class.java)
        private val CIK: Field<String> = DSL.field("cik", String::class.java)
        private val NAME: Field<String> = DSL.field("name", String::class.java)
        private val UPDATED_AT: Field<String> = DSL.field("updated_at", String::class.java)
    }
}
