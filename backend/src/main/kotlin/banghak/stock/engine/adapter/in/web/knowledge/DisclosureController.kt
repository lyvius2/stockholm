package banghak.stock.engine.adapter.`in`.web.knowledge

import banghak.stock.core.domain.knowledge.DisclosureListing
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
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
        fun of(entry: KrDisclosureEntry) =
            DisclosureCorrectionDto(entry.receiptNo, entry.receivedOn.toString())
    }
}

data class DisclosureDto(
    val receiptNo: String,
    val title: String,
    val category: String,
    val receivedOn: String,
    val firstSeenAt: Instant,
    val isCorrection: Boolean,
    val correctedBy: DisclosureCorrectionDto?,
    val url: String,
) {
    companion object {
        fun of(listing: DisclosureListing): DisclosureDto {
            val entry = listing.disclosure.entry
            return DisclosureDto(
                receiptNo = entry.receiptNo,
                title = entry.baseName,
                category = listing.disclosure.category.name,
                receivedOn = entry.receivedOn.toString(),
                firstSeenAt = listing.disclosure.firstSeenAt,
                isCorrection = entry.isCorrection,
                correctedBy = listing.correctedBy?.let(DisclosureCorrectionDto::of),
                url = KrDisclosure.viewerUrlOf(entry.receiptNo),
            )
        }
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
