package banghak.stock.engine.adapter.`in`.web.pension

import banghak.stock.core.domain.error.NotFoundException
import banghak.stock.core.domain.pension.HoldingRow
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.pension.PensionHoldingsReport
import banghak.stock.core.usecase.BrowsePensionHoldingsUseCase
import banghak.stock.engine.adapter.`in`.web.common.MoneyDto
import banghak.stock.shared.config.RuntimeProfiles
import com.fasterxml.jackson.annotation.JsonProperty
import java.time.Instant
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

data class PensionDatasetDto(
    val datasetId: String,
    val asOf: String,
    val publishedOn: String,
    val title: String,
    @get:JsonProperty("isAmendment") val isAmendment: Boolean,
) {
    companion object {
        fun of(dataset: PensionDataset) =
            PensionDatasetDto(
                dataset.datasetId,
                dataset.asOf.toString(),
                dataset.publishedOn.toString(),
                dataset.title,
                dataset.isAmendment,
            )
    }
}

data class PensionHoldingDto(
    val rank: Int,
    val companyName: String,
    val cusip: String?,
    val shares: String?,
    val valuation: MoneyDto,
    val status: String,
    val sharesChange: String?,
    val weight: String?,
    val stake: String?,
) {
    companion object {
        fun of(row: HoldingRow) =
            PensionHoldingDto(
                rank = row.holding.rank,
                companyName = row.holding.companyName,
                cusip = row.holding.cusip,
                shares = row.holding.shares?.toPlainString(),
                valuation = MoneyDto.of(row.holding.valuation),
                status = row.status.name,
                sharesChange = row.sharesChange?.toPlainString(),
                weight = row.holding.weight?.ratio?.toPlainString(),
                stake = row.holding.stake?.ratio?.toPlainString(),
            )
    }
}

data class PensionQuarterlyResponse(
    val dataset: PensionDatasetDto,
    val previousAsOf: String?,
    val fetchedAt: Instant,
    val totalValuation: MoneyDto?,
    val holdings: List<PensionHoldingDto>,
    val soldOut: List<PensionHoldingDto>,
) {
    companion object {
        fun of(report: PensionHoldingsReport) =
            PensionQuarterlyResponse(
                dataset = PensionDatasetDto.of(report.current.dataset),
                previousAsOf = report.previous?.asOf?.toString(),
                fetchedAt = report.current.fetchedAt,
                totalValuation = report.current.totalValuation?.let(MoneyDto::of),
                holdings = report.rows.map(PensionHoldingDto::of),
                soldOut = report.soldOut.map(PensionHoldingDto::of),
            )
    }
}

/**
 * 국민연금 해외주식 보유 현황(F13).
 * 설치 공용 자료라 로그인한 누구에게나 같은 값을 줌.
 */
@RestController
@RequestMapping("/pension")
@Profile(RuntimeProfiles.ENGINE)
class PensionController(private val holdings: BrowsePensionHoldingsUseCase) {
    @GetMapping("/quarterly")
    fun quarterly(): PensionQuarterlyResponse =
        PensionQuarterlyResponse.of(
            holdings.quarterly() ?: throw NotFoundException("아직 받은 국민연금 보유 자료가 없습니다")
        )

    /**
     * 연간 전 지역 보유.
     * 응답 모양은 분기와 같고 주식 수·전분기 대비는 비어 있으며 비중·지분율이 채워짐.
     */
    @GetMapping("/annual")
    fun annual(): PensionQuarterlyResponse =
        PensionQuarterlyResponse.of(
            holdings.annual() ?: throw NotFoundException("아직 받은 국민연금 연간 보유 자료가 없습니다")
        )
}
