package banghak.stock.engine.adapter.out.edgar

import banghak.stock.core.domain.account.CredentialFields
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.SecretKey
import banghak.stock.core.domain.error.SecretMissingException
import banghak.stock.engine.adapter.out.keychain.SecretReader
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component

/**
 * SEC에 보내는 User-Agent를 만듦.
 * SEC는 연락처가 없는 요청을 막으므로 admin이 넣은 연락처 이메일을 붙임.
 * 이메일은 비밀값이 아니지만 개인정보이므로 로그·예외에 싣지 않음.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class EdgarUserAgent(private val secrets: SecretReader) {
    /** @throws SecretMissingException 연락처 이메일이 설정되지 않았으면 발생함 */
    fun value(): String {
        val email =
            secrets.read(
                SecretKey.shared(
                    CredentialKind.SEC_CONTACT_EMAIL.secretName(CredentialFields.VALUE)
                )
            ) ?: throw SecretMissingException("SEC에 밝힐 연락처 이메일이 설정되어 있지 않습니다")
        val revealed = email.reveal()
        try {
            val contact = String(revealed)
            // 형식이 다른 값(줄바꿈·한글 등)은 HTTP 헤더에 넣을 수 없고, 넣으려다 난 오류 문구에 값이 실릴 수 있어 미리 거름
            if (!EMAIL.matches(contact))
                throw SecretMissingException("SEC에 밝힐 연락처 이메일의 형식이 올바르지 않습니다")
            return "$PRODUCT ($contact)"
        } finally {
            revealed.fill(Char.MIN_VALUE)
            email.wipe()
        }
    }

    companion object {
        private const val PRODUCT = "Stockholm/0.1"
        private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    }
}
