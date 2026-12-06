package banghak.stock.engine.adapter.out.keychain

import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.SecretStoreFailureException
import banghak.stock.core.port.SecretStoreContractTest
import banghak.stock.core.port.SecretStorePort
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIf
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS

/**
 * 실제 macOS Keychain으로 계약을 검증함.
 * 항목은 임시 계정 이름 아래 만들고 테스트 뒤 지움.
 * macOS가 아니거나 `security`가 없으면 건너뜀(CI).
 */
@EnabledOnOs(OS.MAC)
@EnabledIf("securityCommandExists")
class KeychainSecretStoreTest : SecretStoreContractTest() {
    override fun newStore(): SecretStorePort =
        KeychainSecretStore(
            KeychainProperties(account = "stockholm-test-" + UUID.randomUUID().toString().take(8))
        )

    @Test
    @DisplayName("Keychain이 그대로 돌려주지 못하는 값(한글)은 저장 실패로 올리고 항목을 남기지 않음")
    fun refusesValuesThatDoNotRoundTrip() {
        val store = newStore()
        val key = SecretKey.shared("CONTRACT_TEST_ROUND_TRIP")

        assertThatThrownBy { store.put(key, SecretValue.of("비밀 값 123")) }
            .isInstanceOf(SecretStoreFailureException::class.java)
        assertThat(store.exists(key)).isFalse()
    }

    companion object {
        @JvmStatic
        fun securityCommandExists(): Boolean = Files.isExecutable(Path.of("/usr/bin/security"))
    }
}
