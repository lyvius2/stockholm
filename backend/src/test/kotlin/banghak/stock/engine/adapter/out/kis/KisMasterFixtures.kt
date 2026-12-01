package banghak.stock.engine.adapter.out.kis

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 실제 파일과 줄 길이·관리종목 자리만 같은 가짜 마스터 파일을 만듦. */
object KisMasterFixtures {
    const val ROWS = 600

    /** 종목코드는 [prefix] 뒤에 번호를 붙여 만들고, [administrative]에 든 코드만 관리종목으로 표시함. */
    fun content(board: KisMasterBoard, prefix: String, administrative: Set<String>): ByteArray =
        (0 until ROWS)
            .joinToString("") { index ->
                val code = prefix + index.toString().padStart(5, '0')
                line(board, code, if (code in administrative) 'Y' else 'N') + "\n"
            }
            .toByteArray(Charsets.US_ASCII)

    fun line(board: KisMasterBoard, code: String, flag: Char): String {
        val chars = CharArray(board.lineLength) { ' ' }
        code.forEachIndexed { index, char -> chars[index] = char }
        chars[board.administrativeAt] = flag
        return String(chars)
    }

    fun zip(content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("master.mst"))
            zip.write(content)
            zip.closeEntry()
        }
        return out.toByteArray()
    }
}
