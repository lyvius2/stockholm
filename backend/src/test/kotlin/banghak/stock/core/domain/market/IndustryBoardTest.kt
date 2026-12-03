package banghak.stock.core.domain.market

import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.money.Percent
import java.math.BigDecimal
import java.time.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class IndustryBoardTest {
    private val industry = Industry("26", "전자 부품·컴퓨터·영상·음향·통신장비 제조업")
    private val asOf = LocalDate.of(2026, 12, 2)
    private val samsung = Symbol(Market.KR, "005930")
    private val hynix = Symbol(Market.KR, "000660")
    private val lg = Symbol(Market.KR, "066570")

    @Test
    @DisplayName("순위는 기준일 시가총액이 큰 순서이고, 수익률은 20거래일 전 대비 시가총액 변화율이며 초과 수익률은 그 차임")
    fun ranksByMarketCapAndComputesReturns() {
        val board =
            IndustryBoard(
                industry,
                asOf,
                today =
                    listOf(quote(hynix, "261", "100", "300"), quote(samsung, "264", "110", "550")),
                previousDay = emptyList(),
                baseline =
                    listOf(quote(hynix, "261", "100", "300"), quote(samsung, "264", "100", "500")),
            )

        val standing = board.viewOf(samsung, ::nameOf)!!.standing

        assertThat(standing.rank).isEqualTo(1)
        assertThat(standing.memberCount).isEqualTo(2)
        assertThat(standing.stockReturn).isEqualTo(Percent.ofRatio("0.1"))
        // (550 + 300) ÷ (500 + 300) − 1
        assertThat(standing.industryReturn).isEqualTo(Percent.ofRatio("0.0625"))
        assertThat(standing.excessReturn).isEqualTo(Percent.ofRatio("0.0375"))
        assertThat(board.viewOf(hynix, ::nameOf)!!.standing.rank).isEqualTo(2)
    }

    @Test
    @DisplayName("산업군 수익률은 두 날 모두 값이 있는 종목만으로 계산하고, 20거래일 전 값이 없으면 수익률을 모르는 것으로 둠")
    fun returnsUseOnlyMembersPresentOnBothDays() {
        val newlyListed = quote(lg, "264", "50", "1000")
        val board =
            IndustryBoard(
                industry,
                asOf,
                today = listOf(quote(samsung, "264", "110", "550"), newlyListed),
                previousDay = emptyList(),
                baseline = listOf(quote(samsung, "264", "100", "500")),
            )

        assertThat(board.viewOf(samsung, ::nameOf)!!.standing.industryReturn)
            .isEqualTo(Percent.ofRatio("0.1"))
        val listed = board.viewOf(lg, ::nameOf)!!.standing
        assertThat(listed.stockReturn).isNull()
        assertThat(listed.excessReturn).isNull()

        val noBaseline =
            IndustryBoard(industry, asOf, listOf(newlyListed), emptyList(), emptyList())
        assertThat(noBaseline.viewOf(lg, ::nameOf)!!.standing.industryReturn).isNull()
    }

    @Test
    @DisplayName("관련 종목은 자기를 빼고 소분류가 같은 종목을 먼저, 그 안에서는 시가총액이 큰 순서로 열 개까지 고름")
    fun peersPreferSameSubclass() {
        val others =
            (1..12).map {
                quote(Symbol(Market.KR, "1000%02d".format(it)), "261", "10", "${it * 10}")
            }
        val sameSubclassSmall = quote(lg, "264", "10", "1")
        val board =
            IndustryBoard(
                industry,
                asOf,
                today = others + sameSubclassSmall + quote(samsung, "264", "110", "550"),
                previousDay = emptyList(),
                baseline = emptyList(),
            )

        val peers = board.viewOf(samsung, ::nameOf)!!.peers

        assertThat(peers).hasSize(10)
        assertThat(peers.first().symbol).isEqualTo(lg)
        assertThat(peers.drop(1).map { it.marketCap.amount })
            .containsExactlyElementsOf((12 downTo 4).map { BigDecimal(it * 10) })
        assertThat(peers.map { it.symbol }).doesNotContain(samsung)
    }

    @Test
    @DisplayName("관련 종목의 등락률은 직전 거래일 종가 대비이고, 직전 값이 없으면 모르는 것으로 두며 이름은 넘겨받은 함수로 찾음")
    fun peerDayChange() {
        val board =
            IndustryBoard(
                industry,
                asOf,
                today =
                    listOf(
                        quote(samsung, "264", "110", "550"),
                        quote(hynix, "261", "99", "300"),
                        quote(lg, "264", "50", "100"),
                    ),
                previousDay = listOf(quote(hynix, "261", "100", "303")),
                baseline = emptyList(),
            )

        val peers = board.viewOf(samsung, ::nameOf)!!.peers.associateBy { it.symbol }

        assertThat(peers[hynix]?.dayChange).isEqualTo(Percent.ofRatio("-0.01"))
        assertThat(peers[hynix]?.close).isEqualTo(Money.of("99", Currency.KRW))
        assertThat(peers[hynix]?.name).isEqualTo("종목000660")
        assertThat(peers[lg]?.dayChange).isNull()
    }

    @Test
    @DisplayName("기준일에 값이 없는 종목은 자리를 알 수 없고, 업종 코드는 앞 두 자리로 중분류를 찾음")
    fun unknownSymbolAndDivisionLookup() {
        val board = IndustryBoard(industry, asOf, emptyList(), emptyList(), emptyList())
        assertThat(board.viewOf(samsung, ::nameOf)).isNull()

        assertThat(KsicDivisions.of("264")).isEqualTo(industry)
        assertThat(KsicDivisions.of("64992")?.name).isEqualTo("금융업")
        assertThat(KsicDivisions.of("2")).isNull()
        assertThat(KsicDivisions.of("99")).isNull()
        assertThat(KrShareCodes.commonShareOf(Symbol(Market.KR, "005935"))).isEqualTo(samsung)
    }

    private fun quote(symbol: Symbol, industryCode: String, close: String, marketCap: String) =
        IndustryQuote(symbol, industryCode, BigDecimal(close), BigDecimal(marketCap))

    private fun nameOf(symbol: Symbol) = "종목${symbol.code}"
}
