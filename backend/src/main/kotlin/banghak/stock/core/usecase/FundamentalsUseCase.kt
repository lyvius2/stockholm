package banghak.stock.core.usecase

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
