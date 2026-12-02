package banghak.stock.core.usecase

/** 한국거래소 일별 확정치 수집. */
interface CollectKrxDailyUseCase {
    /**
     * 최근 며칠 중 아직 받지 않은 날의 주식·ETF·지수 값을 받아 저장함.
     * 받지 못한 날은 다음 실행에서 다시 시도함.
     */
    fun collectMissing()
}

/** 한국거래소 일별 확정치의 과거 적재. */
interface BackfillKrxDailyUseCase {
    /**
     * [from]부터 어제까지 아직 받지 않은 평일을 오래된 날부터 받아 저장함.
     * 하루에 여섯 번씩 초당 한 번 부르므로 여러 해를 받으면 몇 시간이 걸리며, 도중에 멈춰도 다시 부르면 받지 않은 날부터 이어 감.
     * 거래소가 거래일에도 가끔 빈 응답을 주므로 새로 저장되는 날이 없을 때까지 남은 날을 다시 훑음.
     * 연달아 받지 못하면 거래소 장애로 보고 멈춤.
     */
    fun backfill(from: java.time.LocalDate)
}
