package banghak.stock.core.usecase

/** 한국거래소 일별 확정치 수집. */
interface CollectKrxDailyUseCase {
    /**
     * 최근 며칠 중 아직 받지 않은 날의 주식·ETF·지수 값을 받아 저장함.
     * 받지 못한 날은 다음 실행에서 다시 시도함.
     */
    fun collectMissing()
}
