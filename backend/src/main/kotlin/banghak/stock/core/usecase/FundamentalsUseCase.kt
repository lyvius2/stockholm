package banghak.stock.core.usecase

import banghak.stock.core.domain.market.StockDividends
import banghak.stock.core.domain.market.StockFinancials
import banghak.stock.core.domain.market.Symbol

/** 종목 정보 서랍의 재무제표. */
interface BrowseFinancialsUseCase {
    /**
     * 가장 최근 사업보고서의 재무제표(최근 3개년)를 돌려줌.
     * 재무제표를 모으지 않는 시장의 종목이거나 사업보고서가 없으면 null.
     *
     * @throws banghak.stock.core.domain.error.SecretMissingException 출처의 키가 등록되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 받지 못했으면 발생함
     */
    fun annual(symbol: Symbol): StockFinancials?
}

/** 종목 정보 서랍의 배당. */
interface BrowseDividendsUseCase {
    /**
     * 최근 여섯 해의 배당 결정 공시로 만든 배당 이력을 돌려줌.
     * 출처를 받지 못해도 저장해 둔 결정이 있으면 그것으로 답함.
     * 배당을 모으지 않는 시장의 종목이면 null.
     *
     * @throws banghak.stock.core.domain.error.SecretMissingException 출처의 키가 등록되지 않았고 저장된 결정도 없으면
     * 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 받지 못했고 저장된 결정도 없으면 발생함
     */
    fun history(symbol: Symbol): StockDividends?
}
