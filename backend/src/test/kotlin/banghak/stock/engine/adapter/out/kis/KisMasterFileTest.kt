package banghak.stock.engine.adapter.out.kis

import banghak.stock.core.domain.error.MarketDataUnavailableException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class KisMasterFileTest {
    @Test
    @DisplayName("관리종목 자리는 유가증권 123번째·코스닥 118번째 바이트(0부터)임")
    fun administrativePositions() {
        assertThat(KisMasterBoard.KOSPI.administrativeAt).isEqualTo(123)
        assertThat(KisMasterBoard.KOSDAQ.administrativeAt).isEqualTo(118)
    }

    @Test
    @DisplayName("줄마다 종목코드와 관리종목 여부를 읽고, 줄 끝의 CR은 무시함")
    fun readsCodeAndFlag() {
        val content = KisMasterFixtures.content(KisMasterBoard.KOSPI, "0", setOf("000007"))
        val windows = String(content, Charsets.US_ASCII).replace("\n", "\r\n").toByteArray()

        listOf(content, windows).forEach { bytes ->
            val rows = KisMasterFile.parse(KisMasterBoard.KOSPI, bytes)

            assertThat(rows).hasSize(KisMasterFixtures.ROWS)
            assertThat(rows.filter { it.isAdministrative }.map { it.code })
                .containsExactly("000007")
        }
    }

    @Test
    @DisplayName("줄 길이가 한 줄이라도 다르면 열이 밀렸을 수 있으므로 전체를 거부함")
    fun rejectsShiftedLines() {
        val content = KisMasterFixtures.content(KisMasterBoard.KOSDAQ, "1", emptySet())

        assertThatThrownBy {
                KisMasterFile.parse(KisMasterBoard.KOSDAQ, content + "X\n".toByteArray())
            }
            .isInstanceOf(MarketDataUnavailableException::class.java)
        assertThatThrownBy { KisMasterFile.parse(KisMasterBoard.KOSPI, content) }
            .isInstanceOf(MarketDataUnavailableException::class.java)
    }

    @Test
    @DisplayName("관리종목 자리에 Y·N이 아닌 값이 있거나 종목이 500개에 못 미치면 거부함")
    fun rejectsUnknownFlagAndTruncatedFile() {
        val board = KisMasterBoard.KOSPI
        val odd =
            KisMasterFixtures.content(board, "0", emptySet()) +
                (KisMasterFixtures.line(board, "099999", '1') + "\n").toByteArray()
        val short = (KisMasterFixtures.line(board, "005930", 'N') + "\n").repeat(499).toByteArray()

        assertThatThrownBy { KisMasterFile.parse(board, odd) }
            .isInstanceOf(MarketDataUnavailableException::class.java)
        assertThatThrownBy { KisMasterFile.parse(board, short) }
            .isInstanceOf(MarketDataUnavailableException::class.java)
    }
}
