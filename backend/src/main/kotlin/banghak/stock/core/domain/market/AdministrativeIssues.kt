package banghak.stock.core.domain.market

import banghak.stock.core.domain.error.InvalidValueException
import java.time.Duration
import java.time.Instant

/**
 * 국내 관리종목 지정 현황의 한 시점 사본.
 * 출처는 하루에 한 번 갱신되는 종목 마스터 파일이므로, 오래된 사본은 믿지 않고 모름으로 답함.
 * 모름(null)은 자동 매수 제외 필터에서 제외로 처리됨.
 *
 * @param listed 사본에 실린 국내 종목코드 전체
 * @param administrative 그중 관리종목으로 지정된 종목코드
 * @param publishedAt 출처가 파일을 마지막으로 갱신한 시각
 * @param fetchedAt 우리가 파일을 받은 시각
 */
data class AdministrativeIssues(
    val listed: Set<String>,
    val administrative: Set<String>,
    val publishedAt: Instant,
    val fetchedAt: Instant,
) {
    init {
        if (!listed.containsAll(administrative))
            throw InvalidValueException("관리종목은 사본에 실린 종목이어야 합니다")
    }

    /**
     * 관리종목 여부를 돌려줌.
     *
     * @param symbol 확인할 종목
     * @param now 판단 기준 시각
     * @return 관리종목이면 true, 아니면 false. 국내 종목이 아니거나 사본에 없는 종목이거나 사본이 오래됐으면 null(모름)임
     */
    fun isAdministrative(symbol: Symbol, now: Instant): Boolean? {
        if (symbol.market != Market.KR || isStale(now)) return null
        if (symbol.code !in listed) return null
        return symbol.code in administrative
    }

    /** 받은 지 [MAX_FETCH_AGE] 이상이거나 출처가 갱신한 지 [MAX_PUBLISH_AGE] 이상이면 오래된 사본임(경계 포함). */
    fun isStale(now: Instant): Boolean =
        Duration.between(fetchedAt, now) >= MAX_FETCH_AGE ||
            Duration.between(publishedAt, now) >= MAX_PUBLISH_AGE

    companion object {
        /** 하루 한 번 다시 받으므로 이틀 동안 받지 못했으면 받기에 문제가 생긴 것으로 봄. */
        val MAX_FETCH_AGE: Duration = Duration.ofHours(48)

        /** 출처가 휴일에 파일을 갱신하는지 알 수 없어 가장 긴 연휴(열흘)를 넘는 14일로 잡음. */
        val MAX_PUBLISH_AGE: Duration = Duration.ofDays(14)
    }
}
