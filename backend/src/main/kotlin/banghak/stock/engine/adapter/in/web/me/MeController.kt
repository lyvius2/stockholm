package banghak.stock.engine.adapter.`in`.web.me

import banghak.stock.core.domain.account.NotificationChannel
import banghak.stock.core.domain.account.NotificationKind
import banghak.stock.core.domain.account.NotificationPreferences
import banghak.stock.core.domain.account.Principal
import banghak.stock.core.domain.account.ProfileUpdate
import banghak.stock.core.domain.account.QuietHours
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.usecase.AccountUseCase
import banghak.stock.core.usecase.ChangePasswordCommand
import banghak.stock.core.usecase.CredentialAdminUseCase
import banghak.stock.core.usecase.NotificationPreferencesUseCase
import banghak.stock.engine.adapter.`in`.web.common.enumOf
import banghak.stock.engine.adapter.`in`.web.session.ProfileResponse
import banghak.stock.engine.adapter.`in`.web.setup.CredentialCheckResponse
import banghak.stock.engine.adapter.`in`.web.setup.CredentialRequest
import banghak.stock.shared.config.RuntimeProfiles
import com.fasterxml.jackson.annotation.JsonProperty
import java.time.LocalTime
import java.time.format.DateTimeParseException
import java.util.Base64
import org.springframework.context.annotation.Profile
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

data class ChangePasswordRequest(
    val currentPassword: String,
    val newPassword: String,
    val newPasswordConfirmation: String,
)

data class TotpStartRequest(val currentCode: String)

data class TotpEnrollmentResponse(val totpQrPngBase64: String, val totpManualKey: String)

data class TotpConfirmRequest(val code: String)

data class RecoveryCodesResponse(val codes: List<String>)

data class ProfileRequest(
    val displayName: String = "",
    val email: String? = null,
    val slackUserId: String? = null,
    val autoStopOnLogout: Boolean = false,
) {
    fun toDomain() = ProfileUpdate(displayName.trim(), email, slackUserId, autoStopOnLogout)
}

data class QuietHoursDto(
    val isEnabled: Boolean = false,
    val from: String = "23:00",
    val to: String = "07:00",
)

/**
 * 조회 응답과 저장 본문이 같은 모양(`api-notification-preferences`).
 * 채널 값은 APP·MACOS·SLACK.
 */
data class NotificationPreferencesDto(
    val channels: Map<String, List<String>> = emptyMap(),
    val urgent: List<String> = emptyList(),
    val quietHours: QuietHoursDto = QuietHoursDto(),
    @get:JsonProperty("slackIncludesAmounts") val slackIncludesAmounts: Boolean = false,
) {
    fun toDomain(): NotificationPreferences =
        NotificationPreferences(
                channels =
                    channels.entries.associate { (kind, names) ->
                        enumOf<NotificationKind>(kind, "알림 종류") to
                            names.map { enumOf<NotificationChannel>(it, "알림 채널") }.toSet()
                    },
                urgent = urgent.map { enumOf<NotificationKind>(it, "알림 종류") }.toSet(),
                quietHours =
                    QuietHours(
                        quietHours.isEnabled,
                        parseTime(quietHours.from),
                        parseTime(quietHours.to),
                    ),
                slackIncludesAmounts = slackIncludesAmounts,
            )
            .normalized()

    private fun parseTime(text: String): LocalTime =
        try {
            LocalTime.parse(text)
        } catch (e: DateTimeParseException) {
            throw InvalidValueException("시각은 HH:mm 형식이어야 합니다: $text")
        }

    companion object {
        fun of(preferences: NotificationPreferences): NotificationPreferencesDto {
            val normalized = preferences.normalized()
            return NotificationPreferencesDto(
                channels =
                    NotificationKind.entries.associate { kind ->
                        kind.name to
                            normalized.channelsOf(kind).sortedBy { it.ordinal }.map { it.name }
                    },
                urgent =
                    NotificationKind.entries.filter { normalized.isUrgent(it) }.map { it.name },
                quietHours =
                    QuietHoursDto(
                        normalized.quietHours.isEnabled,
                        normalized.quietHours.from.toString(),
                        normalized.quietHours.to.toString(),
                    ),
                slackIncludesAmounts = normalized.slackIncludesAmounts,
            )
        }
    }
}

/**
 * 본인 계정.
 * 본인 세션만.
 */
@RestController
@RequestMapping("/me")
@Profile(RuntimeProfiles.ENGINE)
class MeController(
    private val account: AccountUseCase,
    private val credentials: CredentialAdminUseCase,
    private val notifications: NotificationPreferencesUseCase,
) {
    @GetMapping
    fun me(principal: Principal): ProfileResponse = ProfileResponse.from(account.me(principal))

    @PutMapping("/profile")
    fun updateProfile(
        principal: Principal,
        @RequestBody request: ProfileRequest,
    ): ProfileResponse = ProfileResponse.from(account.updateProfile(principal, request.toDomain()))

    @GetMapping("/notifications")
    fun notifications(principal: Principal): NotificationPreferencesDto =
        NotificationPreferencesDto.of(notifications.notificationPreferences(principal.userId))

    @PutMapping("/notifications")
    fun saveNotifications(
        principal: Principal,
        @RequestBody request: NotificationPreferencesDto,
    ): NotificationPreferencesDto {
        val preferences = request.toDomain()
        notifications.saveNotificationPreferences(
            principal.userId,
            principal.session.deviceId,
            preferences,
        )
        return NotificationPreferencesDto.of(preferences)
    }

    @PutMapping("/password")
    fun changePassword(principal: Principal, @RequestBody request: ChangePasswordRequest) {
        val current = request.currentPassword.toCharArray()
        val new = request.newPassword.toCharArray()
        val confirmation = request.newPasswordConfirmation.toCharArray()
        try {
            account.changePassword(principal, ChangePasswordCommand(current, new, confirmation))
        } finally {
            listOf(current, new, confirmation).forEach { it.fill(Char.MIN_VALUE) }
        }
    }

    @PostMapping("/totp")
    fun startTotp(
        principal: Principal,
        @RequestBody request: TotpStartRequest,
    ): TotpEnrollmentResponse {
        val enrollment = account.startTotpReenrollment(principal, request.currentCode)
        return TotpEnrollmentResponse(
            Base64.getEncoder().encodeToString(enrollment.qrPng),
            enrollment.manualKey,
        )
    }

    @PostMapping("/totp/confirm")
    fun confirmTotp(principal: Principal, @RequestBody request: TotpConfirmRequest) {
        account.confirmTotpReenrollment(principal, request.code)
    }

    @PostMapping("/recovery-codes")
    fun reissueRecoveryCodes(principal: Principal): RecoveryCodesResponse =
        RecoveryCodesResponse(account.reissueRecoveryCodes(principal))

    @PutMapping("/credentials/toss")
    fun replaceToss(
        principal: Principal,
        @RequestBody request: CredentialRequest,
    ): CredentialCheckResponse =
        CredentialCheckResponse.from(
            credentials.replaceOwnToss(
                principal,
                request.fields
                    .filterValues { it.isNotBlank() }
                    .mapValues { SecretValue.of(it.value.trim()) },
            )
        )
}
