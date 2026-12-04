package banghak.stock.core.usecase

import banghak.stock.core.domain.market.StockDividends
import banghak.stock.core.domain.market.StockFinancials
import banghak.stock.core.domain.market.StockIndustry
import banghak.stock.core.domain.market.Symbol

/** 종목 정보 서랍의 재무제표. */
interface BrowseFinancialsUseCase {
    /**
     * 가장 최근 연간 보고서의 재무제표(최근 3개년)를 돌려줌.
     * 법인을 찾지 못했거나 연간 보고서가 없으면 null.
     *
     * @throws banghak.stock.core.domain.error.SecretMissingException 출처의 키가 등록되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 받지 못했으면 발생함
     */
    fun annual(symbol: Symbol): StockFinancials?
}

/** 종목 정보 서랍의 배당. */
interface BrowseDividendsUseCase {
    /**
     * 배당 이력을 돌려줌.
     * 국내 종목은 최근 여섯 해의 배당 결정 공시로 만들고, 출처를 받지 못해도 저장해 둔 결정이 있으면 그것으로 답함.
     * 미국 종목은 배당 자료의 출처에서 받아 만듦.
     * 법인을 찾지 못한 국내 종목이면 null.
     *
     * @throws banghak.stock.core.domain.error.SecretMissingException 출처의 키가 등록되지 않았고 저장된 결정도 없으면
     * 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 국내 출처를 받지 못했고 저장된 결정도
     * 없으면 발생함
     * @throws banghak.stock.core.domain.error.MarketDataUnavailableException 미국 출처를 받지 못했거나 호출 한도를
     * 넘었으면 발생함
     */
    fun history(symbol: Symbol): StockDividends?
}

/** 종목 정보 서랍의 산업군과 관련 종목. */
interface BrowseIndustryUseCase {
    /**
     * 종목의 산업군 안 자리(시가총액 순위, 최근 20거래일 수익률)와 같은 산업군의 시가총액 상위 종목을 돌려줌.
     * 산업 분류를 모으지 않는 시장의 종목이거나, 업종 코드나 일별 시세를 아직 받지 못했으면 null.
     */
    fun industry(symbol: Symbol): StockIndustry?
}

/** 법인 업종 코드의 수집. */
interface SyncCorpIndustryUseCase {
    /**
     * 업종 코드를 아직 받지 않은 법인을 한 묶음 받아 저장함.
     * 키가 없거나 받지 못하면 멈추고 다음 실행에서 이어 감.
     */
    fun syncMissing()
}
