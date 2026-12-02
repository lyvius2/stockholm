package banghak.stock.core.usecase

import banghak.stock.core.domain.pension.PensionHoldingsReport

/** 국민연금 해외주식 보유 자료의 갱신 확인. */
interface CheckPensionHoldingsUseCase {
    /**
     * 마지막 확인이 하루를 넘겼으면 출처마다 새 자료가 있는지 보고, 있으면 받아 저장하며 변화를 기록함.
     * 처음 적재할 때는 지난 자료를 모두 받되 변화 기록은 남기지 않음.
     */
    fun checkIfStale()
}

/** 저장된 국민연금 보유 자료의 조회. */
interface BrowsePensionHoldingsUseCase {
    /**
     * 가장 최근 분기의 13F 보유를 그 앞 분기와 견주어 돌려줌.
     * 받은 자료가 아직 없으면 null.
     * 저장된 것만 읽고 출처를 부르지 않음.
     */
    fun quarterly(): PensionHoldingsReport?

    /**
     * 가장 최근 기준일의 연간 보유(전 지역)를 돌려줌.
     * 연간 자료에는 주식 수가 없어 앞선 자료와의 증감은 견주지 않음.
     * 받은 자료가 아직 없으면 null.
     */
    fun annual(): PensionHoldingsReport?
}
