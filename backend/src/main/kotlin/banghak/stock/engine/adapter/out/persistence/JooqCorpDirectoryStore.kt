package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.knowledge.KrCorp
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.CorpDirectoryStorePort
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
 * 고유번호 대응을 jOOQ 일괄 upsert로 저장함.
 * 기업개황이 채우는 열(업종 코드·결산월·설립일)은 건드리지 않음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class JooqCorpDirectoryStore(private val dsl: DSLContext) : CorpDirectoryStorePort {
    @Transactional
    override fun replace(corps: List<KrCorp>, at: Instant) {
        corps.chunked(ROWS_PER_STATEMENT).forEach { chunk -> upsert(chunk, at) }
        // 이번 목록에 없던 법인은 방금 시각으로 갱신되지 않았으므로 종목과의 대응만 지움
        dsl.update(DART_CORP)
            .setNull(STOCK_CODE)
            .where(UPDATED_AT.lt(text(at)))
            .and(STOCK_CODE.isNotNull)
            .execute()
    }

    @Transactional(readOnly = true)
    override fun corpCodeOf(symbol: Symbol): String? =
        if (symbol.market != Market.KR) null
        else
            dsl.select(CORP_CODE)
                .from(DART_CORP)
                .where(STOCK_CODE.eq(symbol.code))
                .orderBy(UPDATED_AT.desc(), CORP_CODE.desc())
                .limit(1)
                .fetchOne(CORP_CODE)

    @Transactional(readOnly = true)
    override fun lastSyncedAt(): Instant? =
        dsl.select(DSL.max(UPDATED_AT))
            .from(DART_CORP)
            .fetchOne(0, String::class.java)
            ?.let(Instant::parse)

    private fun upsert(corps: List<KrCorp>, at: Instant) {
        var insert =
            dsl.insertInto(DART_CORP, CORP_CODE, STOCK_CODE, CORP_NAME, CORP_NAME_ENG, UPDATED_AT)
        corps.forEach {
            insert = insert.values(it.corpCode, it.symbol.code, it.name, it.englishName, text(at))
        }
        insert
            .onConflict(CORP_CODE)
            .doUpdate()
            .set(STOCK_CODE, DSL.excluded(STOCK_CODE))
            .set(CORP_NAME, DSL.excluded(CORP_NAME))
            .set(CORP_NAME_ENG, DSL.excluded(CORP_NAME_ENG))
            .set(UPDATED_AT, DSL.excluded(UPDATED_AT))
            .execute()
    }

    private fun text(at: Instant): String = InstantTextConverter.FORMAT.format(at)

    companion object {
        private const val ROWS_PER_STATEMENT = 500
        private val DART_CORP = DSL.table("dart_corp")
        private val CORP_CODE: Field<String> = DSL.field("corp_code", String::class.java)
        private val STOCK_CODE: Field<String> = DSL.field("stock_code", String::class.java)
        private val CORP_NAME: Field<String> = DSL.field("corp_name", String::class.java)
        private val CORP_NAME_ENG: Field<String> = DSL.field("corp_name_eng", String::class.java)
        private val UPDATED_AT: Field<String> = DSL.field("updated_at", String::class.java)
    }
}
