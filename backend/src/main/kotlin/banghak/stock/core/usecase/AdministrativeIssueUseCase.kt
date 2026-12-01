package banghak.stock.core.usecase

import banghak.stock.core.domain.market.Symbol

/** 관리종목 지정 현황을 주기적으로 다시 받음. */
interface RefreshAdministrativeIssuesUseCase {
    /**
     * 사본이 없거나 받은 지 오래됐으면 다시 받음.
     * 받지 못하면 지난 사본을 그대로 둠.
     */
    fun refreshIfStale()
}

/** 관리종목 여부 조회. */
interface LookupAdministrativeIssueUseCase {
    /** 관리종목이면 true, 아니면 false, 알 수 없으면 null을 돌려줌. */
    fun isAdministrative(symbol: Symbol): Boolean?
}
