package banghak.stock.core.port

import banghak.stock.core.domain.knowledge.KrCorp
import banghak.stock.core.domain.market.IndustryQuote
import banghak.stock.core.domain.market.Symbol
import java.time.Instant
import java.time.LocalDate

/** 국내 법인 고유번호 목록의 출처. */
interface CorpDirectoryPort {
    /**
     * 종목코드가 있는 법인 전체를 받음.
     * 한 종목코드에는 법인 하나만 돌려줌.
     *
     * @throws banghak.stock.core.domain.error.SecretMissingException 출처의 키가 등록되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 받지 못했거나 읽을 수 없으면 발생함
     */
    fun listedCorps(): List<KrCorp>
}

/**
 * 고유번호 대응의 저장소.
 * 설치 공용 캐시임.
 */
interface CorpDirectoryStorePort {
    /**
     * 받은 목록으로 대응을 통째로 바꿈.
     * 목록에서 빠진 법인은 종목과의 대응만 지움.
     */
    fun replace(corps: List<KrCorp>, at: Instant)

    /** 대응을 모르면 null. */
    fun corpCodeOf(symbol: Symbol): String?

    /**
     * 마지막으로 목록을 바꾼 시각.
     * 한 번도 받지 않았으면 null.
     */
    fun lastSyncedAt(): Instant?
}

/** 법인의 업종 코드를 주는 출처. */
interface CorpIndustryPort {
    /**
     * 법인의 업종 코드(한국표준산업분류)를 돌려줌.
     * 출처에 업종이 적혀 있지 않으면 빈 문자열.
     *
     * @param corpCode 출처에서의 법인 식별자(DART 고유번호)
     * @throws banghak.stock.core.domain.error.SecretMissingException 출처의 키가 등록되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 받지 못했으면 발생함
     */
    fun industryCodeOf(corpCode: String): String
}

/**
 * 법인의 업종 코드와 산업군별 종목 값의 저장소.
 * 설치 공용 캐시임.
 */
interface CorpIndustryStorePort {
    /** 종목이 있는데 업종 코드를 아직 받지 않은 법인의 고유번호를 [limit]개까지 돌려줌. */
    fun corpsWithoutIndustry(limit: Int): List<String>

    /** 업종이 없는 법인은 빈 문자열로 저장해 다시 묻지 않게 함. */
    fun saveIndustry(corpCode: String, industryCode: String, at: Instant)

    /**
     * 종목의 법인 업종 코드.
     * 아직 받지 않았거나 업종이 없으면 null.
     */
    fun industryCodeOf(symbol: Symbol): String?

    /** 일별 시세가 있는 최근 거래일을 늦은 날부터 [count]개까지 돌려줌. */
    fun recentTradingDays(count: Int): List<LocalDate>

    /** 업종 코드가 [divisionCode]로 시작하는 법인들의 [day] 종가와 시가총액. */
    fun quotesOf(divisionCode: String, day: LocalDate): List<IndustryQuote>
}
