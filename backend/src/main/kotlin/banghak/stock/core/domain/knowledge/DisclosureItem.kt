package banghak.stock.core.domain.knowledge

import java.time.Instant
import java.time.LocalDate

/** 한 공시를 고친 정정본. */
data class DisclosureCorrection(val id: String, val receivedOn: LocalDate)

/**
 * 종목의 공시 목록 한 줄(국내 DART 공시와 미국 SEC 제출 서류 공통).
 *
 * @param id 출처에서의 식별자(DART 접수번호, SEC 접수번호)
 * @param firstSeenAt 데몬이 감시하다 처음 본 시각. 화면이 열릴 때 받아 온 것이면 null
 * @param acceptedAt 출처가 접수한 시각. 출처가 날짜만 주면 null
 * @param correctedBy 이 공시를 고친 정정본. 고쳐진 적이 없거나 알 수 없으면 null
 */
data class DisclosureItem(
    val id: String,
    val title: String,
    val category: DisclosureCategory,
    val receivedOn: LocalDate,
    val firstSeenAt: Instant?,
    val acceptedAt: Instant?,
    val isCorrection: Boolean,
    val correctedBy: DisclosureCorrection?,
    val url: String,
)
