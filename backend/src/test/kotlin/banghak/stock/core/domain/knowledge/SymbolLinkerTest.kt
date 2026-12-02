package banghak.stock.core.domain.knowledge

import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class SymbolLinkerTest {
    private val samsung = Symbol(Market.KR, "005930")
    private val lg = Symbol(Market.KR, "003550")
    private val lgElectronics = Symbol(Market.KR, "066570")
    private val linker =
        SymbolLinker(
            mapOf(
                "삼성전자" to samsung,
                "LG" to lg,
                "LG전자" to lgElectronics,
                "K" to Symbol(Market.KR, "000001"),
            )
        )

    @Test
    @DisplayName("제목에 나온 종목은 제목 근거로, 요약에만 나온 종목은 본문 근거로 이음")
    fun titleBeatsBody() {
        val links = linker.link("삼성전자가 실적을 발표했다", "삼성전자와 LG전자의 3분기 실적")

        assertThat(links)
            .containsExactly(
                SymbolLink(samsung, SymbolLinkBasis.TITLE),
                SymbolLink(lgElectronics, SymbolLinkBasis.BODY),
            )
    }

    @Test
    @DisplayName("다른 이름을 품은 이름은 긴 쪽에만 이어지고, 짧은 이름이 따로 나오면 둘 다 이어짐")
    fun longestNameWins() {
        assertThat(linker.link("LG전자 신제품", "").map { it.symbol }).containsExactly(lgElectronics)
        assertThat(linker.link("LG전자와 LG의 주가", "").map { it.symbol })
            .containsExactlyInAnyOrder(lgElectronics, lg)
    }

    @Test
    @DisplayName("이름이 나오지 않으면 잇지 않고, 한 글자 이름은 쓰지 않음")
    fun noMatchAndSingleCharNames() {
        assertThat(linker.link("환율 동향", "원화가 강세를 보였다")).isEmpty()
        assertThat(linker.link("K 방산 수출", "")).isEmpty()
    }
}
