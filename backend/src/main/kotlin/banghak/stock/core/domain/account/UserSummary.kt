package banghak.stock.core.domain.account

import banghak.stock.core.domain.identity.Role
import banghak.stock.core.domain.identity.UserId
import java.time.Instant

/**
 * 로그인 모달·회원 관리 표가 보는 사용자 요약.
 * 비밀값·키 값은 담지 않음.
 */
data class UserSummary(
    val userId: UserId,
    val displayName: String,
    val role: Role,
    val status: UserStatus,
    val isTotpEnrolled: Boolean,
    val tossKeyDecision: TossDecision,
    val lockedUntil: Instant?,
    val createdAt: Instant,
    val email: String? = null,
    val slackUserId: String? = null,
    val autoStopOnLogout: Boolean = false,
)

/**
 * 회원정보 변경(F21 기본 탭·보안 탭).
 * 이메일·Slack 수신 계정은 비우면 null로 저장함.
 */
data class ProfileUpdate(
    val displayName: String,
    val email: String?,
    val slackUserId: String?,
    val autoStopOnLogout: Boolean,
) {
    val normalizedEmail: String?
        get() = email?.trim()?.takeIf { it.isNotEmpty() }

    init {
        PasswordPolicy.validateDisplayName(displayName)
        val normalized = normalizedEmail
        if (normalized != null && !EMAIL.matches(normalized))
            throw banghak.stock.core.domain.error.InvalidValueException("이메일 형식이 아닙니다")
    }

    val normalizedSlackUserId: String?
        get() = slackUserId?.trim()?.takeIf { it.isNotEmpty() }

    companion object {
        private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    }
}
