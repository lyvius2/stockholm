package banghak.stock.core.port

import banghak.stock.core.domain.knowledge.KrCorp
import banghak.stock.core.domain.market.Symbol
import java.time.Instant

/** 국내 법인 고유번호 목록의 출처. */
interface CorpDirectoryPort {
    /**
     * 종목코드가 있는 법인 전체를 받음.
     * 한 종목코드에는 법인 하나만 돌려줌.
     *
     * @throws banghak.stock.core.domain.error.SecretMissingException 출처의 키가 등록되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 받지 못했거나 읽을 수 없으면 발생함
     */
    fun listedCorps(): List<KrCorp>
}

/**
 * 고유번호 대응의 저장소.
 * 설치 공용 캐시임.
 */
interface CorpDirectoryStorePort {
    /**
     * 받은 목록으로 대응을 통째로 바꿈.
     * 목록에서 빠진 법인은 종목과의 대응만 지움.
     */
    fun replace(corps: List<KrCorp>, at: Instant)

    /** 대응을 모르면 null. */
    fun corpCodeOf(symbol: Symbol): String?

    /**
     * 마지막으로 목록을 바꾼 시각.
     * 한 번도 받지 않았으면 null.
     */
    fun lastSyncedAt(): Instant?
}
