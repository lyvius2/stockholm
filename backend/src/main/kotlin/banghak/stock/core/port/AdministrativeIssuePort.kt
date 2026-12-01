package banghak.stock.core.port

import banghak.stock.core.domain.market.AdministrativeIssues

/** 국내 관리종목 지정 현황의 출처. */
interface AdministrativeIssuePort {
    /**
     * 유가증권·코스닥 전체의 현황을 새로 받음.
     *
     * @throws banghak.stock.core.domain.error.MarketDataUnavailableException 받지 못했거나 파일 모양이 알던 것과
     * 다르면 발생함
     */
    fun fetch(): AdministrativeIssues
}
