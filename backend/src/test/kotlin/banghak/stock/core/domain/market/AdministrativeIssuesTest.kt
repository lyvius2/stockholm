package banghak.stock.core.domain.market

import banghak.stock.core.domain.error.InvalidValueException
import java.time.Duration
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class AdministrativeIssuesTest {
    private val fetchedAt = Instant.parse("2026-12-01T10:00:00Z")
    private val issues =
        AdministrativeIssues(
            listed = setOf("005930", "001570"),
            administrative = setOf("001570"),
            publishedAt = fetchedAt.minus(Duration.ofHours(1)),
            fetchedAt = fetchedAt,
        )
    private val samsung = Symbol(Market.KR, "005930")
    private val flagged = Symbol(Market.KR, "001570")

    @Test
    @DisplayName("지정 종목은 true, 사본에 있는 나머지는 false, 사본에 없는 종목과 미국 종목은 모름")
    fun answersOnlyForListedKoreanStocks() {
        assertThat(issues.isAdministrative(flagged, fetchedAt)).isTrue()
        assertThat(issues.isAdministrative(samsung, fetchedAt)).isFalse()
        assertThat(issues.isAdministrative(Symbol(Market.KR, "999999"), fetchedAt)).isNull()
        assertThat(issues.isAdministrative(Symbol(Market.US, "NVDA"), fetchedAt)).isNull()
    }

    @Test
    @DisplayName("받은 지 48시간 직전까지는 답하고, 정확히 48시간이면 모름")
    fun fetchAgeBoundary() {
        val limit = fetchedAt.plus(AdministrativeIssues.MAX_FETCH_AGE)

        assertThat(issues.isAdministrative(flagged, limit.minusMillis(1))).isTrue()
        assertThat(issues.isAdministrative(flagged, limit)).isNull()
        assertThat(issues.isAdministrative(samsung, limit)).isNull()
    }

    @Test
    @DisplayName("방금 받았어도 출처가 갱신한 지 정확히 14일이면 모름, 그 직전까지는 답함")
    fun publishAgeBoundary() {
        val now = Instant.parse("2026-12-15T00:00:00Z")
        val old =
            issues.copy(
                publishedAt = now.minus(AdministrativeIssues.MAX_PUBLISH_AGE),
                fetchedAt = now,
            )

        assertThat(old.isAdministrative(samsung, now)).isNull()
        assertThat(
                old.copy(publishedAt = old.publishedAt.plusMillis(1)).isAdministrative(samsung, now)
            )
            .isFalse()
    }

    @Test
    @DisplayName("사본에 없는 종목을 관리종목으로 넣을 수 없음")
    fun administrativeMustBeListed() {
        assertThatThrownBy { issues.copy(administrative = setOf("123456")) }
            .isInstanceOf(InvalidValueException::class.java)
    }
}
