package banghak.stock.core.domain.notification

import banghak.stock.core.domain.account.NotificationKind
import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.pension.PensionDataset
import banghak.stock.core.domain.pension.PensionSource
import banghak.stock.core.domain.trading.FillIncrement
import banghak.stock.core.domain.trading.OrderOrigin
import banghak.stock.core.domain.trading.OrderSide
import banghak.stock.core.domain.trading.Quantity
import banghak.stock.core.domain.trading.TradingFixtures
import java.time.Instant
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class NoticesTest {
    private val user = TradingFixtures.user
    private val samsung = TradingFixtures.samsung
    private val at = Instant.parse("2026-12-04T01:00:00Z")

    @Test
    @DisplayName("체결 알림은 방향·종목 이름·수량·평균 단가를 적고 그 종목의 주문 표를 가리키며, 이름을 모르면 코드로 적음")
    fun fillNotice() {
        val fill =
            FillIncrement(
                user,
                "B-1",
                samsung,
                OrderSide.BUY,
                Quantity.of(10),
                Money.of(742000, Currency.KRW),
                Money.zero(Currency.KRW),
                Money.zero(Currency.KRW),
                OrderOrigin.MANUAL,
                at,
            )

        val draft = Notices.filled(fill, "삼성전자")

        assertThat(draft.kind).isEqualTo(NotificationKind.FILL)
        assertThat(draft.title).isEqualTo("매수 체결 · 삼성전자 10주 @74,200원")
        assertThat(draft.link).isEqualTo(NotificationLink(NotificationTarget.STOCK_ORDERS, samsung))
        assertThat(draft.dedupeKey).isEqualTo("B-1:${at.toEpochMilli()}")
        assertThat(Notices.filled(fill.copy(side = OrderSide.SELL), null).title)
            .isEqualTo("매도 체결 · 005930 10주 @74,200원")
    }

    @Test
    @DisplayName("미국 종목의 체결 알림은 소수점 수량과 달러 단가를 그대로 적음")
    fun fillNoticeInDollars() {
        val nvidia = TradingFixtures.nvidia
        val fill =
            FillIncrement(
                user,
                "B-2",
                nvidia,
                OrderSide.SELL,
                Quantity.of("1.5"),
                Money.of("213.86", Currency.USD),
                Money.zero(Currency.USD),
                Money.zero(Currency.USD),
                OrderOrigin.MANUAL,
                at,
            )

        assertThat(Notices.filled(fill, "엔비디아").title).isEqualTo("매도 체결 · 엔비디아 1.5주 @$142.57")
    }

    @Test
    @DisplayName("공시 알림은 분류와 회사 이름을 제목에, 공백 채움을 뗀 보고서 이름을 본문에 적고 접수번호로 중복을 막음")
    fun disclosureNotice() {
        val disclosure =
            KrDisclosure(
                KrDisclosureEntry(
                    "20261204000001",
                    "00126380",
                    "삼성전자",
                    samsung,
                    "주요사항보고서          (유상증자결정)",
                    "삼성전자",
                    LocalDate.of(2026, 12, 4),
                    "",
                ),
                DisclosureCategory.BAD,
                at,
            )

        val draft = Notices.disclosed(user, disclosure)

        assertThat(draft.kind).isEqualTo(NotificationKind.DISCLOSURE)
        assertThat(draft.title).isEqualTo("악재 공시 · 삼성전자")
        assertThat(draft.body).isEqualTo("주요사항보고서 (유상증자결정)")
        assertThat(draft.dedupeKey).isEqualTo("20261204000001")
        assertThat(draft.link)
            .isEqualTo(NotificationLink(NotificationTarget.STOCK_DISCLOSURES, samsung))
        assertThat(
                Notices.disclosed(user, disclosure.copy(category = DisclosureCategory.UNCLASSIFIED))
                    .title
            )
            .isEqualTo("새 공시 · 삼성전자")
    }

    @Test
    @DisplayName("연기금 알림은 새 자료와 정정 보고서를 가려 적고 자료 식별자로 중복을 막음")
    fun pensionNotice() {
        val dataset =
            PensionDataset(
                PensionSource.EDGAR_13F,
                "0001608046-26-000010",
                LocalDate.of(2026, 9, 30),
                LocalDate.of(2026, 11, 14),
                "13F-HR",
            )

        val draft = Notices.pensionUpdated(user, dataset)

        assertThat(draft.kind).isEqualTo(NotificationKind.DATA_UPDATE)
        assertThat(draft.title).isEqualTo("국민연금 보유 자료가 새로 나왔습니다")
        assertThat(draft.body).isEqualTo("2026-09-30 기준 · 13F-HR")
        assertThat(draft.dedupeKey).isEqualTo("pension:0001608046-26-000010")
        assertThat(draft.link).isEqualTo(NotificationLink(NotificationTarget.PENSION_HOLDINGS))
        assertThat(Notices.pensionUpdated(user, dataset.copy(isAmendment = true)).title)
            .isEqualTo("국민연금 보유 자료의 정정 보고서가 나왔습니다")
    }
}
