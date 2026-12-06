package banghak.stock.engine.adapter.out.keychain

import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.SecretStoreFailureException
import banghak.stock.core.port.SecretStorePort
import banghak.stock.shared.config.RuntimeProfiles
import java.io.IOException
import java.io.OutputStreamWriter
import java.nio.CharBuffer
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component

/**
 * macOS Keychain 위의 비밀 저장소.
 * `security` 명령을 자식 프로세스로 부름.
 * 저장할 값은 명령 인자가 아니라 표준 입력으로 넘겨 프로세스 목록에 보이지 않게 함.
 * `security add-generic-password -w`의 입력 프롬프트는 값을 128자에서 잘라 저장하므로 쓰지 않음.
 * 대신 명령을 표준 입력으로 받는 모드(`security -i`)에 값을 16진수(`-X`)로 넘겨 길이와 문자에 상관없이 그대로 저장함.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class KeychainSecretStore(private val properties: KeychainProperties) :
    SecretStorePort, SecretReader {
    override fun put(key: SecretKey, value: SecretValue) {
        val secret = value.reveal()
        val hex = hexOf(secret)
        try {
            val exitCode = runInteractive(addCommand(key), hex).exitCode
            if (exitCode != 0)
                throw SecretStoreFailureException("Keychain에 저장하지 못했습니다($key): exit $exitCode")
            if (!isStoredAs(key, secret)) {
                // 잘리거나 바뀐 값이 "등록됨"으로 남지 않게 지움
                delete(key)
                throw SecretStoreFailureException("Keychain에 값이 그대로 저장되지 않아 지웠습니다($key)")
            }
        } finally {
            secret.fill(Char.MIN_VALUE)
            hex.fill(Char.MIN_VALUE)
        }
    }

    private fun addCommand(key: SecretKey): String {
        val words = listOf(properties.account, key.path)
        // 표준 입력의 명령 줄은 공백과 따옴표로 낱말을 나누므로 그런 글자가 든 이름은 받지 않음
        if (words.any { !SAFE_WORD.matches(it) })
            throw SecretStoreFailureException("Keychain 항목 이름에 쓸 수 없는 글자가 있습니다($key)")
        return "add-generic-password -a ${properties.account} -s ${key.path} -U -X "
    }

    private fun isStoredAs(key: SecretKey, secret: CharArray): Boolean {
        val stored = read(key) ?: return false
        val revealed = stored.reveal()
        try {
            return revealed.contentEquals(secret)
        } finally {
            revealed.fill(Char.MIN_VALUE)
            stored.wipe()
        }
    }

    private fun hexOf(secret: CharArray): CharArray {
        val bytes = StandardCharsets.UTF_8.encode(CharBuffer.wrap(secret))
        val hex = CharArray(bytes.remaining() * 2)
        var index = 0
        while (bytes.hasRemaining()) {
            val byte = bytes.get().toInt() and BYTE_MASK
            hex[index++] = HEX_DIGITS[byte shr NIBBLE_BITS]
            hex[index++] = HEX_DIGITS[byte and NIBBLE_MASK]
        }
        if (bytes.hasArray()) bytes.array().fill(0)
        return hex
    }

    override fun exists(key: SecretKey): Boolean =
        when (
            val exitCode =
                run(listOf("find-generic-password", "-a", properties.account, "-s", key.path))
                    .exitCode
        ) {
            0 -> true
            NOT_FOUND -> false
            else -> throw SecretStoreFailureException("Keychain을 조회하지 못했습니다($key): exit $exitCode")
        }

    override fun delete(key: SecretKey) {
        val exitCode =
            run(listOf("delete-generic-password", "-a", properties.account, "-s", key.path))
                .exitCode
        if (exitCode != 0 && exitCode != NOT_FOUND)
            throw SecretStoreFailureException("Keychain에서 삭제하지 못했습니다($key): exit $exitCode")
    }

    override fun read(key: SecretKey): SecretValue? {
        val result =
            run(listOf("find-generic-password", "-a", properties.account, "-s", key.path, "-w"))
        return when (result.exitCode) {
            0 -> SecretValue(result.stdout.trimEnd('\n', '\r').toCharArray())
            NOT_FOUND -> null
            else ->
                throw SecretStoreFailureException(
                    "Keychain에서 읽지 못했습니다($key): exit ${result.exitCode}"
                )
        }
    }

    private fun run(arguments: List<String>): CommandResult = execute(arguments) {}

    /** [command] 뒤에 [secretHex]를 붙인 한 줄을 표준 입력으로 넘겨 실행함. */
    private fun runInteractive(command: String, secretHex: CharArray): CommandResult =
        execute(listOf(INTERACTIVE)) { writer ->
            writer.write(command)
            writer.write(secretHex)
            writer.write("\n")
        }

    private fun execute(
        arguments: List<String>,
        feed: (OutputStreamWriter) -> Unit,
    ): CommandResult {
        val process =
            try {
                ProcessBuilder(listOf(SECURITY) + arguments).start()
            } catch (e: IOException) {
                throw SecretStoreFailureException("security 명령을 실행하지 못했습니다", e)
            }
        OutputStreamWriter(process.outputStream, StandardCharsets.UTF_8).use(feed)
        val stdout =
            process.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        // stderr는 값이 섞일 수 있어 읽어서 버림
        process.errorStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
        if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            throw SecretStoreFailureException("security 명령이 ${TIMEOUT_SECONDS}초 안에 끝나지 않았습니다")
        }
        return CommandResult(process.exitValue(), stdout)
    }

    private data class CommandResult(val exitCode: Int, val stdout: String)

    companion object {
        private const val SECURITY = "/usr/bin/security"
        // security는 항목이 없을 때 44(errSecItemNotFound)로 끝남
        private const val NOT_FOUND = 44
        private const val INTERACTIVE = "-i"
        private const val HEX_DIGITS = "0123456789abcdef"
        private const val BYTE_MASK = 0xFF
        private const val NIBBLE_MASK = 0x0F
        private const val NIBBLE_BITS = 4
        private val SAFE_WORD = Regex("""[A-Za-z0-9_./:@-]+""")
        private const val TIMEOUT_SECONDS = 10L
    }
}
