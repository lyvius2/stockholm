package banghak.stock.core.usecase

import banghak.stock.core.domain.market.IndexTicker

/**
 * 상단 바 지수 티커(F23).
 * 정보 표시일 뿐 자동 주문의 입력이 아님.
 */
interface LookupIndexTickerUseCase {
    /**
     * 마지막으로 만든 티커.
     * 첫 갱신 전에는 저장된 마지막 값으로 채운 세트임(지연 표시).
     */
    fun current(): IndexTicker
}

/** 5분마다 지수 세트를 고르고 값을 새로 받아 화면에 밀어 보냄. */
interface RefreshIndexTickerUseCase {
    fun refresh(): IndexTicker

    /**
     * 아직 값이 하나도 없을 때만 새로 받음.
     * 설치 직후나 키 등록 직후에 다음 5분 주기까지 티커가 비어 있지 않게 하려는 것임.
     */
    fun refreshIfEmpty()
}
