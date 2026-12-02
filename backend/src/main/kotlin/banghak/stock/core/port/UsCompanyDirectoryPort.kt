package banghak.stock.core.port

import banghak.stock.core.domain.knowledge.UsCompany
import banghak.stock.core.domain.market.Symbol
import java.time.Instant

/** 미국 티커와 CIK 대응의 출처. */
interface UsCompanyDirectoryPort {
    /**
     * 티커가 있는 회사 전체를 받음.
     *
     * @throws banghak.stock.core.domain.error.SecretMissingException SEC에 밝힐 연락처 이메일이 설정되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 받지 못했으면 발생함
     */
    fun companies(): List<UsCompany>
}

/**
 * 티커와 CIK 대응의 저장소.
 * 설치 공용 캐시임.
 */
interface UsCompanyDirectoryStorePort {
    /**
     * 받은 목록으로 대응을 통째로 바꿈.
     * 목록에서 빠진 티커는 지움.
     */
    fun replace(companies: List<UsCompany>, at: Instant)

    /** 대응을 모르면 null. */
    fun cikOf(symbol: Symbol): String?

    /**
     * 마지막으로 목록을 바꾼 시각.
     * 한 번도 받지 않았으면 null.
     */
    fun lastSyncedAt(): Instant?
}
