package banghak.stock.core.domain.account

import java.time.LocalTime
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class NotificationPreferencesTest {
    @Test
    @DisplayName("기본값은 설계 표 그대로: 체결은 세 채널, 데이터 갱신은 앱 안만, 긴급은 가드레일·승인·킬 스위치·키 문제")
    fun defaultsFollowDesign() {
        val d = NotificationPreferences.DEFAULT
        assertThat(d.channelsOf(NotificationKind.FILL))
            .containsExactlyInAnyOrder(
                NotificationChannel.APP,
                NotificationChannel.MACOS,
                NotificationChannel.SLACK,
            )
        assertThat(d.channelsOf(NotificationKind.DATA_UPDATE))
            .containsExactly(NotificationChannel.APP)
        assertThat(d.channelsOf(NotificationKind.REPORT))
            .containsExactlyInAnyOrder(NotificationChannel.APP, NotificationChannel.SLACK)
        assertThat(d.urgent)
            .containsExactlyInAnyOrder(
                NotificationKind.GUARDRAIL,
                NotificationKind.APPROVAL,
                NotificationKind.KILL_SWITCH,
                NotificationKind.KEY_ISSUE,
            )
        assertThat(d.quietHours)
            .isEqualTo(QuietHours(false, LocalTime.of(23, 0), LocalTime.of(7, 0)))
        assertThat(d.slackIncludesAmounts).isFalse()
    }

    @Test
    @DisplayName("끌 수 없는 칸은 되돌림: 체결의 앱 안 알림과 킬 스위치의 긴급")
    fun normalizesFixedCells() {
        val tampered =
            NotificationPreferences(
                channels = mapOf(NotificationKind.FILL to setOf(NotificationChannel.SLACK)),
                urgent = emptySet(),
                quietHours = QuietHours.DEFAULT,
                slackIncludesAmounts = true,
            )

        val normalized = tampered.normalized()

        assertThat(normalized.channelsOf(NotificationKind.FILL))
            .containsExactlyInAnyOrder(NotificationChannel.APP, NotificationChannel.SLACK)
        assertThat(normalized.isUrgent(NotificationKind.KILL_SWITCH)).isTrue()
        assertThat(normalized.isUrgent(NotificationKind.GUARDRAIL)).isFalse()
        // 빠진 종류는 기본값으로 채움
        assertThat(normalized.channelsOf(NotificationKind.REPORT))
            .containsExactlyInAnyOrder(NotificationChannel.APP, NotificationChannel.SLACK)
    }

    @Test
    @DisplayName("JSON 으로 적고 같은 값으로 읽음")
    fun roundTrips() {
        val custom =
            NotificationPreferences.DEFAULT.copy(
                channels =
                    NotificationPreferences.DEFAULT.channels +
                        (NotificationKind.DEBATE_DONE to setOf(NotificationChannel.APP)),
                urgent = setOf(NotificationKind.KILL_SWITCH),
                quietHours = QuietHours(true, LocalTime.of(22, 30), LocalTime.of(6, 0)),
                slackIncludesAmounts = true,
            )

        val json = NotificationPreferencesCodec.encode(custom)

        assertThat(json).contains("\"DEBATE_DONE\":\"A\"").contains("\"quietFrom\":\"22:30\"")
        assertThat(NotificationPreferencesCodec.decode(json)).isEqualTo(custom.normalized())
        assertThat(
                NotificationPreferencesCodec.decode(
                    NotificationPreferencesCodec.encode(NotificationPreferences.DEFAULT)
                )
            )
            .isEqualTo(NotificationPreferences.DEFAULT)
    }
}
