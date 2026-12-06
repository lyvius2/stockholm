package banghak.stock.engine.adapter.`in`.web

import banghak.stock.core.domain.account.CredentialCheck
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.CredentialMeta
import banghak.stock.core.domain.account.NotificationChannel
import banghak.stock.core.domain.account.NotificationKind
import banghak.stock.core.domain.account.NotificationPreferences
import banghak.stock.core.domain.account.Principal
import banghak.stock.core.domain.account.ProfileUpdate
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.account.TossDecision
import banghak.stock.core.domain.account.TotpEnrollment
import banghak.stock.core.domain.account.UserStatus
import banghak.stock.core.domain.account.UserSummary
import banghak.stock.core.domain.identity.DeviceId
import banghak.stock.core.domain.identity.Role
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.usecase.AccountUseCase
import banghak.stock.core.usecase.ChangePasswordCommand
import banghak.stock.core.usecase.CredentialAdminUseCase
import banghak.stock.core.usecase.NotificationPreferencesUseCase
import banghak.stock.engine.adapter.`in`.web.me.MeController
import banghak.stock.support.web.ApiTestSupport
import banghak.stock.support.web.ApiTestSupport.assertConforms
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/** 회원정보 변경·알림 설정 API가 세션 사용자로 usecase를 부르고 스키마에 맞는 응답을 돌려줌. */
class MeApiTest {
    private var profile =
        UserSummary(
            userId = TradingFixtures.user,
            displayName = "월터",
            role = Role.ADMIN,
            status = UserStatus.ACTIVE,
            isTotpEnrolled = true,
            tossKeyDecision = TossDecision.REGISTERED,
            lockedUntil = null,
            createdAt = TradingFixtures.now,
        )
    private var savedPreferences: NotificationPreferences? = null
    private val account =
        object : AccountUseCase {
            override fun me(principal: Principal) = profile

            override fun updateProfile(principal: Principal, update: ProfileUpdate): UserSummary {
                profile =
                    profile.copy(
                        displayName = update.displayName,
                        email = update.normalizedEmail,
                        slackUserId = update.normalizedSlackUserId,
                        autoStopOnLogout = update.autoStopOnLogout,
                    )
                return profile
            }

            override fun changePassword(principal: Principal, command: ChangePasswordCommand) = Unit

            override fun startTotpReenrollment(principal: Principal, currentCode: String) =
                TotpEnrollment(ByteArray(0), "KEY")

            override fun confirmTotpReenrollment(principal: Principal, newCode: String) = Unit

            override fun reissueRecoveryCodes(principal: Principal): List<String> = emptyList()
        }
    private val credentials =
        object : CredentialAdminUseCase {
            override fun sharedCredentials(admin: Principal): List<CredentialMeta> = emptyList()

            override fun credentialKinds(admin: Principal): List<CredentialKind> = emptyList()

            override fun replaceShared(
                admin: Principal,
                kind: CredentialKind,
                fields: Map<String, SecretValue>,
            ) = CredentialCheck.Ok()

            override fun deleteShared(admin: Principal, kind: CredentialKind) = Unit

            override fun recheckShared(admin: Principal, kind: CredentialKind) =
                CredentialCheck.Ok()

            override fun replaceOwnToss(principal: Principal, fields: Map<String, SecretValue>) =
                CredentialCheck.Ok()
        }
    private val notifications =
        object : NotificationPreferencesUseCase {
            override fun notificationPreferences(userId: UserId) =
                savedPreferences ?: NotificationPreferences.DEFAULT

            override fun saveNotificationPreferences(
                userId: UserId,
                deviceId: DeviceId,
                preferences: NotificationPreferences,
            ) {
                savedPreferences = preferences
            }
        }
    private val mvc = ApiTestSupport.mockMvc(MeController(account, credentials, notifications))

    @Test
    @DisplayName("회원정보 변경은 이름·이메일·Slack·자동화 정지를 저장하고 갱신된 요약을 돌려줌")
    fun updatesProfile() {
        val body =
            mvc.perform(
                    put("/me/profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            """{"displayName":" 월터2 ","email":"w@example.com","slackUserId":"U0123","autoStopOnLogout":true}"""
                        )
                )
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.displayName").value("월터2"))
                .andExpect(jsonPath("$.slackUserId").value("U0123"))
                .andExpect(jsonPath("$.autoStopOnLogout").value(true))
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-profile")

        mvc.perform(
                put("/me/profile")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """{"displayName":"","email":null,"slackUserId":null,"autoStopOnLogout":false}"""
                    )
            )
            .andExpect(status().isBadRequest)
    }

    @Test
    @DisplayName("알림 설정은 기본값을 주고, 저장하면 끌 수 없는 칸을 되돌린 결과를 돌려줌")
    fun notificationPreferences() {
        val body =
            mvc.perform(get("/me/notifications"))
                .andExpect(status().isOk)
                .andExpect(jsonPath("$.channels.FILL").isArray)
                .andExpect(jsonPath("$.quietHours.from").value("23:00"))
                .andReturn()
                .response
                .contentAsString
        assertConforms(body, "api-notification-preferences")

        val saved =
            mvc.perform(
                    put("/me/notifications")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            """{"channels":{"FILL":["SLACK"],"DEBATE_DONE":[]},"urgent":[],"quietHours":{"isEnabled":true,"from":"22:30","to":"06:00"},"slackIncludesAmounts":true}"""
                        )
                )
                .andExpect(status().isOk)
                .andExpect(
                    jsonPath("$.channels.FILL")
                        .value(org.hamcrest.Matchers.containsInAnyOrder("APP", "SLACK"))
                )
                .andExpect(
                    jsonPath("$.urgent").value(org.hamcrest.Matchers.contains("KILL_SWITCH"))
                )
                .andExpect(jsonPath("$.quietHours.isEnabled").value(true))
                .andReturn()
                .response
                .contentAsString
        assertConforms(saved, "api-notification-preferences")
        assertThat(savedPreferences?.channelsOf(NotificationKind.DEBATE_DONE)).isEmpty()
        assertThat(savedPreferences?.channelsOf(NotificationKind.FILL))
            .containsExactlyInAnyOrder(NotificationChannel.APP, NotificationChannel.SLACK)

        mvc.perform(
                put("/me/notifications")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """{"channels":{"FILL":["PIGEON"]},"urgent":[],"quietHours":{"isEnabled":false,"from":"23:00","to":"07:00"},"slackIncludesAmounts":false}"""
                    )
            )
            .andExpect(status().isBadRequest)
    }
}
