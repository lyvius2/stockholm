package banghak.stock.core.port

import banghak.stock.core.domain.market.FinancialStatements
import banghak.stock.core.domain.market.StatementBasis

/** 재무제표의 출처. */
interface FundamentalsPort {
    /**
     * 한 법인의 [businessYear] 사업보고서에 실린 재무제표(당기·전기·전전기).
     * 그 연도의 보고서가 아직 없거나 그 작성 범위의 재무제표가 없으면 null.
     *
     * @param corpCode 출처에서의 법인 식별자(DART 고유번호)
     * @throws banghak.stock.core.domain.error.SecretMissingException 출처의 키가 등록되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 받지 못했으면 발생함
     */
    fun annual(corpCode: String, businessYear: Int, basis: StatementBasis): FinancialStatements?
}
