package banghak.stock.core.usecase

/** 국민연금 해외주식 보유 자료의 갱신 확인. */
interface CheckPensionHoldingsUseCase {
    /**
     * 마지막 확인이 하루를 넘겼으면 출처마다 새 자료가 있는지 보고, 있으면 받아 저장하며 변화를 기록함.
     * 처음 적재할 때는 지난 자료를 모두 받되 변화 기록은 남기지 않음.
     */
    fun checkIfStale()
}
