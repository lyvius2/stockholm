package banghak.stock.learning

import banghak.stock.shared.config.TlsPolicy
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Tag

/**
 * 외부 API 학습 테스트의 공통 규약.
 * 키는 환경 변수(`STOCKHOLM_TEST_*`)로만 받고 없으면 건너뜀.
 * 그 환경 변수는 scripts/learning-tests.sh가 Keychain의 `stockholm-dev` 항목에서 읽어 채움.
 * 어떤 학습 테스트도 주문 엔드포인트를 부르지 못하게 HTTP 클라이언트가 경로를 막음.
 */
@Tag("learning")
abstract class LearningTestSupport {
    protected fun requireSecret(name: String): String {
        val value = System.getenv("STOCKHOLM_TEST_$name")
        assumeTrue(!value.isNullOrBlank(), "환경 변수 STOCKHOLM_TEST_$name 이 없어 건너뜀")
        return value.orEmpty()
    }

    protected fun httpClient(): OkHttpClient =
        OkHttpClient.Builder()
            .connectionSpecs(TlsPolicy.connectionSpecs)
            .addInterceptor(RefuseOrderEndpoints)
            .build()

    private object RefuseOrderEndpoints : Interceptor {
        private val forbidden = listOf("/orders")

        override fun intercept(chain: Interceptor.Chain): Response {
            val path = chain.request().url.encodedPath
            check(forbidden.none { path.contains(it) }) { "학습 테스트는 주문 엔드포인트를 부를 수 없음: $path" }
            return chain.proceed(chain.request())
        }
    }
}

/**
 * 학습 테스트가 확인한 사실과 응답 표본을 남기는 곳.
 * 사실은 build/learning/{이름}/findings.txt에 한 줄씩, 표본은 WireMock 픽스처 폴더에 저장함.
 */
class LearningNotes(private val name: String) {
    private val findings: Path = Path.of("build/learning/$name/findings.txt")

    fun reset() {
        Files.createDirectories(findings.parent)
        Files.deleteIfExists(findings)
    }

    fun finding(line: String) {
        Files.writeString(
            findings,
            line + "\n",
            StandardOpenOption.CREATE,
            StandardOpenOption.APPEND,
        )
    }

    // 커밋된 픽스처가 실행마다 바뀌지 않게 파일이 없을 때만 저장함.
    fun saveFixture(fileName: String, content: String) {
        val dir = Path.of("src/test/resources/wiremock/$name")
        Files.createDirectories(dir)
        val target = dir.resolve(fileName)
        if (!Files.exists(target)) Files.writeString(target, content)
    }
}
