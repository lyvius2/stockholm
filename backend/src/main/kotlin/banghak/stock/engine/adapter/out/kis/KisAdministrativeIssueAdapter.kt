package banghak.stock.engine.adapter.out.kis

import banghak.stock.core.domain.error.DomainException
import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.market.AdministrativeIssues
import banghak.stock.core.port.AdministrativeIssuePort
import banghak.stock.shared.config.RuntimeProfiles
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker
import java.io.ByteArrayInputStream
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream
import okhttp3.ResponseBody
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import retrofit2.Call
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Streaming

/**
 * 한국투자증권이 인증 없이 배포하는 종목 마스터 파일.
 * 정보 수집 전용이며 주문과 무관함.
 */
interface KisMasterFileClient {
    @Streaming
    @GET("common/master/{zipName}")
    fun download(@Path("zipName") zipName: String): Call<ResponseBody>
}

/**
 * 유가증권·코스닥 마스터 파일에서 관리종목 지정 현황을 읽음.
 * KRX Open API는 유가증권의 관리종목을 알려 주지 않아 이 파일이 두 시장의 출처임.
 * 두 파일 중 하나라도 받지 못하거나 모양이 다르면 전체를 실패로 처리함(절반만 아는 사본을 만들지 않음).
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class KisAdministrativeIssueAdapter(
    private val client: KisMasterFileClient,
    private val clock: Clock,
) : AdministrativeIssuePort {
    @CircuitBreaker(name = "kis-master", fallbackMethod = "fetchUnavailable")
    override fun fetch(): AdministrativeIssues {
        val files =
            KisMasterBoard.entries.map { board -> receive(board, client.download(board.zipName)) }
        val rows = files.flatMap { it.rows }
        return AdministrativeIssues(
            listed = rows.map { it.code }.toSet(),
            administrative = rows.filter { it.isAdministrative }.map { it.code }.toSet(),
            // 두 파일 중 더 오래된 쪽을 사본의 갱신 시각으로 삼음(안전한 쪽)
            publishedAt = files.minOf { it.publishedAt },
            fetchedAt = clock.instant(),
        )
    }

    fun fetchUnavailable(cause: Throwable): AdministrativeIssues =
        throw (cause as? DomainException
            ?: MarketDataUnavailableException("종목 마스터 파일을 받지 못했습니다(${cause::class.simpleName})"))

    private fun receive(board: KisMasterBoard, call: Call<ResponseBody>): ReceivedFile {
        val response =
            try {
                call.execute()
            } catch (e: IOException) {
                throw MarketDataUnavailableException("종목 마스터 파일을 받지 못했습니다(${e::class.simpleName})")
            }
        if (!response.isSuccessful)
            throw MarketDataUnavailableException("종목 마스터 파일을 받지 못했습니다: HTTP ${response.code()}")
        val zipped = response.body()?.use { limited(it) } ?: throw unreadable(board, "응답이 비어 있습니다")
        return ReceivedFile(
            KisMasterFile.parse(board, unzip(board, zipped)),
            publishedAtOf(board, response),
        )
    }

    // 받은 파일은 믿을 수 없는 입력이므로 크기를 제한하고 디스크에 풀지 않음
    private fun limited(body: ResponseBody): ByteArray {
        val bytes = body.byteStream().readNBytes(MAX_ZIP_BYTES + 1)
        if (bytes.size > MAX_ZIP_BYTES) throw MarketDataUnavailableException("종목 마스터 파일이 너무 큽니다")
        return bytes
    }

    private fun unzip(board: KisMasterBoard, zipped: ByteArray): ByteArray =
        try {
            ZipInputStream(ByteArrayInputStream(zipped)).use { zip ->
                zip.nextEntry ?: throw unreadable(board, "압축 파일이 비어 있습니다")
                val content = zip.readNBytes(MAX_MASTER_BYTES + 1)
                if (content.size > MAX_MASTER_BYTES) throw unreadable(board, "파일이 너무 큽니다")
                content
            }
        } catch (e: IOException) {
            throw unreadable(board, "압축을 풀지 못했습니다")
        }

    private fun publishedAtOf(board: KisMasterBoard, response: Response<ResponseBody>): Instant {
        val header = response.headers()[LAST_MODIFIED] ?: throw unreadable(board, "갱신 시각이 없습니다")
        return runCatching {
            ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
        }
            .getOrElse { throw unreadable(board, "갱신 시각을 읽지 못했습니다") }
    }

    private fun unreadable(board: KisMasterBoard, reason: String) =
        MarketDataUnavailableException("종목 마스터 파일(${board.zipName})을 읽지 못했습니다: $reason")

    private class ReceivedFile(val rows: List<KisMasterRow>, val publishedAt: Instant)

    companion object {
        private const val LAST_MODIFIED = "Last-Modified"

        // 실제 파일은 압축 0.1MB, 풀면 1MB 미만임
        private const val MAX_ZIP_BYTES = 5 * 1024 * 1024
        private const val MAX_MASTER_BYTES = 20 * 1024 * 1024
    }
}
