package banghak.stock.core.domain.notification

import banghak.stock.core.domain.account.NotificationKind
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.trading.FillIncrement
import banghak.stock.core.domain.trading.OrderSide
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * 알림의 문구와 중복 방지 키를 만드는 곳.
 * 문구는 화면에 그대로 보이므로 한곳에서 정함.
 */
object Notices {
    /**
     * 새로 체결된 몫의 알림.
     * 한 주문이 여러 번에 나뉘어 체결되면 그때마다 알리므로 키에 체결을 기록한 시각을 넣음.
     *
     * @param stockName 종목 이름. 모르면 종목 코드로 적음
     */
    fun filled(fill: FillIncrement, stockName: String?): NotificationDraft {
        val side = if (fill.side == OrderSide.BUY) "매수" else "매도"
        val name = stockName ?: fill.symbol.code
        val quantity = plain(fill.quantity.value)
        return NotificationDraft(
            userId = fill.userId,
            kind = NotificationKind.FILL,
            dedupeKey = "${fill.brokerOrderId}:${fill.executedAt.toEpochMilli()}",
            title = "$side 체결 · $name ${quantity}주 @${priceOf(fill.unitPrice())}",
            link = NotificationLink(NotificationTarget.STOCK_ORDERS, fill.symbol),
        )
    }

    /**
     * 상장 종목의 새 공시 알림.
     * 받는 사람은 그 종목을 보유했거나 관심종목에 넣은 사용자임.
     */
    fun disclosed(userId: UserId, disclosure: KrDisclosure): NotificationDraft {
        val entry = disclosure.entry
        val symbol = requireNotNull(entry.symbol) { "상장 종목의 공시만 알립니다" }
        return NotificationDraft(
            userId = userId,
            kind = NotificationKind.DISCLOSURE,
            dedupeKey = entry.receiptNo,
            title = "${labelOf(disclosure.category)} · ${entry.corpName}",
            body = entry.reportName.replace(WHITESPACE, " ").trim(),
            link = NotificationLink(NotificationTarget.STOCK_DISCLOSURES, symbol),
        )
    }

    /** 국민연금 보유 자료가 새로 나왔거나 정정됐다는 알림. */
    fun pensionUpdated(userId: UserId, dataset: PensionDataset): NotificationDraft =
        NotificationDraft(
            userId = userId,
            kind = NotificationKind.DATA_UPDATE,
            dedupeKey = "pension:${dataset.datasetId}",
            title =
                if (dataset.isAmendment) "국민연금 보유 자료의 정정 보고서가 나왔습니다" else "국민연금 보유 자료가 새로 나왔습니다",
            body = "${dataset.asOf} 기준 · ${dataset.title}",
            link = NotificationLink(NotificationTarget.PENSION_HOLDINGS),
        )

    private fun labelOf(category: DisclosureCategory): String =
        when (category) {
            DisclosureCategory.BAD -> "악재 공시"
            DisclosureCategory.GOOD -> "호재 공시"
            DisclosureCategory.FINANCIAL -> "재무 공시"
            DisclosureCategory.OWNERSHIP -> "지분 공시"
            DisclosureCategory.NOTICE -> "안내 공시"
            DisclosureCategory.UNCLASSIFIED -> "새 공시"
        }

    private fun priceOf(price: Money): String =
        when (price.currency) {
            Currency.KRW -> plain(price.amount) + "원"
            Currency.USD -> DOLLAR + plain(price.amount)
        }

    // 천 단위 쉼표를 넣고 소수점 아래의 0은 떼어 적음(74,200 · 142.57)
    private fun plain(value: BigDecimal): String =
        DecimalFormat("#,##0.######", DecimalFormatSymbols(Locale.ROOT)).format(value)

    private const val DOLLAR = "$"
    private val WHITESPACE = Regex("\\s+")
}
