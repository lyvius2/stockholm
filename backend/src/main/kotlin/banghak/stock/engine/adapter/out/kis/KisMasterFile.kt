package banghak.stock.engine.adapter.out.kis

import banghak.stock.core.domain.error.MarketDataUnavailableException

/**
 * 한국투자증권 종목 마스터 파일의 시장별 모양.
 * cp949 고정폭이고 한 줄에 한 종목이며, 줄 끝 속성 영역에 관리종목 여부(Y/N)가 있음.
 * 자리는 공식 샘플 코드의 열 폭을 더해 구했고, 코스닥은 KRX 소속부의 관리종목 목록과 맞춰 확인함.
 *
 * @param lineLength 줄바꿈을 뺀 한 줄의 바이트 수
 * @param attributeLength 줄 끝 속성 영역의 바이트 수
 * @param administrativeOffset 속성 영역 안에서 관리종목 여부가 있는 자리(0부터)
 */
enum class KisMasterBoard(
    val zipName: String,
    val lineLength: Int,
    private val attributeLength: Int,
    private val administrativeOffset: Int,
) {
    KOSPI("kospi_code.mst.zip", 288, 227, 62),
    KOSDAQ("kosdaq_code.mst.zip", 282, 221, 57);

    val administrativeAt: Int = lineLength - attributeLength + administrativeOffset
}

/** 마스터 파일 한 줄에서 읽은 종목코드와 관리종목 여부. */
data class KisMasterRow(val code: String, val isAdministrative: Boolean)

/**
 * 마스터 파일 내용을 줄 단위로 읽음.
 * 파일 모양이 알던 것과 조금이라도 다르면 열이 밀렸을 수 있으므로 한 줄도 쓰지 않고 실패함.
 */
object KisMasterFile {
    /**
     * @param board 파일의 시장
     * @param content 압축을 푼 파일 내용
     * @return 줄마다 종목코드와 관리종목 여부
     * @throws MarketDataUnavailableException 줄 길이나 관리종목 값이 알던 것과 다르거나 종목 수가 너무 적으면 발생함
     */
    fun parse(board: KisMasterBoard, content: ByteArray): List<KisMasterRow> {
        val rows = lines(content).map { rowOf(board, it) }
        if (rows.size < MIN_ROWS) throw unexpected(board, "종목이 ${rows.size}개뿐입니다")
        return rows
    }

    private fun rowOf(board: KisMasterBoard, line: ByteArray): KisMasterRow {
        if (line.size != board.lineLength) throw unexpected(board, "줄 길이가 ${line.size}바이트입니다")
        val isAdministrative =
            when (line[board.administrativeAt]) {
                YES -> true
                NO -> false
                else -> throw unexpected(board, "관리종목 자리에 Y·N이 아닌 값이 있습니다")
            }
        return KisMasterRow(String(line, 0, CODE_WIDTH, Charsets.US_ASCII).trim(), isAdministrative)
    }

    private fun lines(content: ByteArray): List<ByteArray> {
        val lines = mutableListOf<ByteArray>()
        var start = 0
        content.forEachIndexed { index, byte ->
            if (byte == NEWLINE) {
                lines += content.copyOfRange(start, lineEnd(content, start, index))
                start = index + 1
            }
        }
        if (start < content.size) lines += content.copyOfRange(start, content.size)
        return lines
    }

    private fun lineEnd(content: ByteArray, start: Int, newlineAt: Int): Int =
        if (newlineAt > start && content[newlineAt - 1] == CARRIAGE_RETURN) newlineAt - 1
        else newlineAt

    private fun unexpected(board: KisMasterBoard, reason: String) =
        MarketDataUnavailableException("종목 마스터 파일(${board.zipName})의 모양이 달라졌습니다: $reason")

    private const val CODE_WIDTH = 9

    // 두 시장 모두 천 종목이 넘으므로 이보다 적으면 잘린 파일로 봄
    private const val MIN_ROWS = 500
    private const val YES = 'Y'.code.toByte()
    private const val NO = 'N'.code.toByte()
    private const val NEWLINE = '\n'.code.toByte()
    private const val CARRIAGE_RETURN = '\r'.code.toByte()
}
