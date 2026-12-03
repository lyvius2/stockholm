package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.market.IndustryQuote
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.CorpIndustryStorePort
import banghak.stock.shared.config.RuntimeProfiles
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import org.jooq.DSLContext
import org.jooq.Field
import org.jooq.impl.DSL
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/**
 * 법인의 업종 코드를 dart_corp에 남기고, 산업군별 종목 값을 법인 표와 일별 시세 표의 조인으로 읽음.
 * 업종 코드만 고치므로 고유번호 대응의 갱신 시각(updated_at)은 건드리지 않음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class JooqIndustryStore(private val dsl: DSLContext) : CorpIndustryStorePort {
    @Transactional(readOnly = true)
    override fun corpsWithoutIndustry(limit: Int): List<String> =
        dsl.select(CORP_CODE)
            .from(DART_CORP)
            .where(STOCK_CODE.isNotNull)
            .and(INDUSTRY_CODE.isNull)
            .orderBy(CORP_CODE)
            .limit(limit)
            .fetch(CORP_CODE)

    @Transactional
    override fun saveIndustry(corpCode: String, industryCode: String, at: Instant) {
        dsl.update(DART_CORP)
            .set(INDUSTRY_CODE_TO_SET, industryCode)
            .where(CORP_CODE.eq(corpCode))
            .execute()
    }

    @Transactional(readOnly = true)
    override fun industryCodeOf(symbol: Symbol): String? =
        if (symbol.market != Market.KR) null
        else
            dsl.select(INDUSTRY_CODE)
                .from(DART_CORP)
                .where(STOCK_CODE.eq(symbol.code))
                .and(INDUSTRY_CODE.isNotNull)
                .and(INDUSTRY_CODE.ne(""))
                .limit(1)
                .fetchOne(INDUSTRY_CODE)

    @Transactional(readOnly = true)
    override fun recentTradingDays(count: Int): List<LocalDate> =
        dsl.selectDistinct(BAS_DD)
            .from(DAILY_PRICE)
            .orderBy(BAS_DD.desc())
            .limit(count)
            .fetch(BAS_DD)
            .map(LocalDate::parse)

    @Transactional(readOnly = true)
    override fun quotesOf(divisionCode: String, day: LocalDate): List<IndustryQuote> =
        dsl.select(STOCK_CODE, INDUSTRY_CODE, CLOSE, MARKET_CAP)
            .from(DART_CORP)
            .join(DAILY_PRICE)
            .on(PRICE_CODE.eq(STOCK_CODE))
            .where(INDUSTRY_CODE.startsWith(divisionCode))
            .and(BAS_DD.eq(day.toString()))
            .and(CLOSE.isNotNull)
            .and(MARKET_CAP.isNotNull)
            .fetch()
            .map {
                IndustryQuote(
                    Symbol(Market.KR, it.value1()),
                    it.value2(),
                    BigDecimal(it.value3()),
                    BigDecimal(it.value4()),
                )
            }

    companion object {
        private val DART_CORP = DSL.table("dart_corp")
        private val DAILY_PRICE = DSL.table("krx_daily_price")
        private val CORP_CODE: Field<String> = DSL.field("dart_corp.corp_code", String::class.java)
        private val STOCK_CODE: Field<String> =
            DSL.field("dart_corp.stock_code", String::class.java)
        private val INDUSTRY_CODE: Field<String> =
            DSL.field("dart_corp.induty_code", String::class.java)
        // SQLite는 UPDATE의 SET 왼쪽에 표 이름을 붙인 열을 받지 않음
        private val INDUSTRY_CODE_TO_SET: Field<String> =
            DSL.field("induty_code", String::class.java)
        private val PRICE_CODE: Field<String> =
            DSL.field("krx_daily_price.code", String::class.java)
        private val BAS_DD: Field<String> = DSL.field("krx_daily_price.bas_dd", String::class.java)
        private val CLOSE: Field<String> = DSL.field("krx_daily_price.close", String::class.java)
        private val MARKET_CAP: Field<String> =
            DSL.field("krx_daily_price.mktcap", String::class.java)
    }
}
