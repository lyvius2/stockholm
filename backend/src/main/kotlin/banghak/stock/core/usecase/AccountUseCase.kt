package banghak.stock.core.usecase

import banghak.stock.core.domain.account.NotificationPreferences
import banghak.stock.core.domain.account.Principal
import banghak.stock.core.domain.account.ProfileUpdate
import banghak.stock.core.domain.account.TotpEnrollment
import banghak.stock.core.domain.account.UserSummary
import banghak.stock.core.domain.identity.DeviceId
import banghak.stock.core.domain.identity.UserId

/**
 * 본인 계정(`/me`).
 * 본인 세션에서만 부를 수 있음.
 */
interface AccountUseCase {
    fun me(principal: Principal): UserSummary

    /**
     * 표시 이름·이메일·Slack 수신 계정·로그아웃 시 자동화 정지 설정을 바꿈.
     *
     * @throws banghak.stock.core.domain.error.InvalidValueException 이름이 규칙에 어긋나거나 다른 사용자가 쓰는 이름이면
     * 발생함
     */
    fun updateProfile(principal: Principal, update: ProfileUpdate): UserSummary

    /** 현재 비밀번호가 맞아야 바꿈. */
    fun changePassword(principal: Principal, command: ChangePasswordCommand)

    /**
     * 현재 TOTP 코드를 확인한 뒤 새 대기 시드를 만듦.
     * 옛 시드는 [confirmTotpReenrollment] 전까지 유효함.
     */
    fun startTotpReenrollment(principal: Principal, currentCode: String): TotpEnrollment

    fun confirmTotpReenrollment(principal: Principal, newCode: String)

    /**
     * step-up이 필요함.
     * 옛 코드는 전부 무효가 되고 새 8개는 이 응답에만 있음.
     */
    fun reissueRecoveryCodes(principal: Principal): List<String>
}

class ChangePasswordCommand(
    val current: CharArray,
    val new: CharArray,
    val confirmation: CharArray,
) {
    override fun toString(): String = "ChangePasswordCommand"
}

/**
 * 알림 설정(F21)의 조회·저장.
 * 사용자 설정이라 동기화 대상임.
 */
interface NotificationPreferencesUseCase {
    /** 설정이 없으면 설계 기본값을 돌려줌. */
    fun notificationPreferences(userId: UserId): NotificationPreferences

    fun saveNotificationPreferences(
        userId: UserId,
        deviceId: DeviceId,
        preferences: NotificationPreferences,
    )
}
