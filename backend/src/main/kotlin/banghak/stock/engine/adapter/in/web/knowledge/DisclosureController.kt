package banghak.stock.engine.adapter.`in`.web.knowledge

import banghak.stock.core.domain.knowledge.DisclosureCorrection
import banghak.stock.core.domain.knowledge.DisclosureItem
import banghak.stock.core.usecase.BrowseDisclosuresUseCase
import banghak.stock.engine.adapter.`in`.web.common.SymbolDto
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Instant
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class DisclosureCorrectionDto(val receiptNo: String, val receivedOn: String) {
    companion object {
        fun of(correction: DisclosureCorrection) =
            DisclosureCorrectionDto(correction.id, correction.receivedOn.toString())
    }
}

data class DisclosureDto(
    val receiptNo: String,
    val title: String,
    val category: String,
    val receivedOn: String,
    val firstSeenAt: Instant?,
    val acceptedAt: Instant?,
    val isCorrection: Boolean,
    val correctedBy: DisclosureCorrectionDto?,
    val url: String,
) {
    companion object {
        fun of(item: DisclosureItem) =
            DisclosureDto(
                receiptNo = item.id,
                title = item.title,
                category = item.category.name,
                receivedOn = item.receivedOn.toString(),
                firstSeenAt = item.firstSeenAt,
                acceptedAt = item.acceptedAt,
                isCorrection = item.isCorrection,
                correctedBy = item.correctedBy?.let(DisclosureCorrectionDto::of),
                url = item.url,
            )
    }
}

data class DisclosuresResponse(val disclosures: List<DisclosureDto>)

/**
 * 종목의 공시 목록.
 * 공시는 설치 공용 자료라 로그인한 누구에게나 같은 값을 줌.
 */
@RestController
@RequestMapping("/disclosures")
@Profile(RuntimeProfiles.ENGINE)
class DisclosureController(private val disclosures: BrowseDisclosuresUseCase) {
    @GetMapping
    fun recent(
        @RequestParam market: String,
        @RequestParam code: String,
        @RequestParam(defaultValue = DEFAULT_LIMIT) limit: Int,
    ): DisclosuresResponse =
        DisclosuresResponse(
            disclosures.recent(SymbolDto(market, code).toSymbol(), limit).map(DisclosureDto::of)
        )

    companion object {
        private const val DEFAULT_LIMIT = "50"
    }
}
