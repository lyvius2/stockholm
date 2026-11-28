package banghak.stock.core.domain.account

import banghak.stock.core.domain.identity.UserId
import java.time.Duration
import java.time.Instant

/**
 * 복구 코드 한 장.
 * 해시만 저장하며 한 번 쓰면 무효가 됨.
 */
data class RecoveryCode(
    val recoveryCodeId: String,
    val userId: UserId,
    val codeHash: String,
    val usedAt: Instant?,
    val createdAt: Instant,
) {
    val isUsable: Boolean
        get() = usedAt == null

    companion object {
        const val COUNT = 8
    }
}

/**
 * 구성원 등록 코드.
 * admin이 발급하며 24시간 동안 한 번만 쓸 수 있고 해시만 저장함.
 */
data class RegistrationCode(
    val registrationCodeId: String,
    val codeHash: String,
    val issuedBy: UserId,
    val issuedAt: Instant,
    val expiresAt: Instant,
    val usedAt: Instant?,
    val usedByUserId: UserId?,
) {
    fun isUsable(now: Instant): Boolean = usedAt == null && now.isBefore(expiresAt)

    companion object {
        val VALIDITY: Duration = Duration.ofHours(24)
    }
}

/**
 * 이 설치(디바이스)의 키쌍 정보.
 * 개인키는 Keychain에, 공개키는 이 표에 저장함.
 */
data class Device(
    val deviceId: banghak.stock.core.domain.identity.DeviceId,
    val publicKey: String,
    val name: String,
    val approvedByDeviceId: banghak.stock.core.domain.identity.DeviceId?,
    val registeredAt: Instant,
    val revokedAt: Instant?,
)
