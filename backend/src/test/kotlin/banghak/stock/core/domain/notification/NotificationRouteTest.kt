package banghak.stock.core.domain.notification

import banghak.stock.core.domain.account.NotificationChannel
import banghak.stock.core.domain.account.NotificationKind
import banghak.stock.core.domain.account.NotificationPreferences
import banghak.stock.core.domain.account.QuietHours
import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.trading.TradingFixtures
import java.time.LocalTime
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class NotificationRouteTest {
    private val noon = LocalTime.of(12, 0)
    private val night = QuietHours(true, LocalTime.of(23, 0), LocalTime.of(7, 0))

    @Test
    @DisplayName("방해 금지는 시작 시각을 포함하고 끝 시각은 포함하지 않으며, 자정을 넘는 구간과 꺼진 설정을 가림")
    fun quietHoursBoundaries() {
        assertThat(night.covers(LocalTime.of(22, 59, 59))).isFalse()
        assertThat(night.covers(LocalTime.of(23, 0))).isTrue()
        assertThat(night.covers(LocalTime.of(3, 0))).isTrue()
        assertThat(night.covers(LocalTime.of(6, 59, 59))).isTrue()
        assertThat(night.covers(LocalTime.of(7, 0))).isFalse()
        assertThat(night.copy(isEnabled = false).covers(LocalTime.of(3, 0))).isFalse()

        val lunch = QuietHours(true, LocalTime.of(12, 0), LocalTime.of(13, 0))
        assertThat(lunch.covers(LocalTime.of(12, 0))).isTrue()
        assertThat(lunch.covers(LocalTime.of(13, 0))).isFalse()
        assertThat(lunch.copy(to = LocalTime.of(12, 0)).covers(LocalTime.of(5, 0))).isTrue()
    }

    @Test
    @DisplayName("기본 설정의 공시 알림은 알림 센터에 남기고 토스트와 macOS 알림을 띄우며, 데이터 갱신은 macOS 알림을 띄우지 않음")
    fun defaultRoutes() {
        val preferences = NotificationPreferences.DEFAULT

        assertThat(NotificationRoute.of(preferences, NotificationKind.DISCLOSURE, noon))
            .isEqualTo(NotificationRoute(isRecorded = true, showsToast = true, showsSystem = true))
        assertThat(NotificationRoute.of(preferences, NotificationKind.DATA_UPDATE, noon))
            .isEqualTo(NotificationRoute(isRecorded = true, showsToast = true, showsSystem = false))
    }

    @Test
    @DisplayName("방해 금지 시간에는 긴급이 아닌 알림을 알림 센터에만 남기고, 긴급 알림은 그대로 띄움")
    fun quietHoursSilenceNonUrgent() {
        val preferences = NotificationPreferences.DEFAULT.copy(quietHours = night)
        val threeAm = LocalTime.of(3, 0)

        assertThat(NotificationRoute.of(preferences, NotificationKind.FILL, threeAm))
            .isEqualTo(
                NotificationRoute(isRecorded = true, showsToast = false, showsSystem = false)
            )
        assertThat(NotificationRoute.of(preferences, NotificationKind.GUARDRAIL, threeAm))
            .isEqualTo(NotificationRoute(isRecorded = true, showsToast = true, showsSystem = true))
    }

    @Test
    @DisplayName("앱 안을 끄면 알림 센터에 남기지 않고, macOS까지 끄면 아무 데도 보내지 않음")
    fun channelsTurnedOff() {
        val systemOnly = withChannels(NotificationKind.DISCLOSURE, NotificationChannel.MACOS)
        val nothing = withChannels(NotificationKind.DISCLOSURE)

        val route = NotificationRoute.of(systemOnly, NotificationKind.DISCLOSURE, noon)
        assertThat(route)
            .isEqualTo(
                NotificationRoute(isRecorded = false, showsToast = false, showsSystem = true)
            )
        assertThat(route.isSilent).isFalse()
        assertThat(NotificationRoute.of(nothing, NotificationKind.DISCLOSURE, noon).isSilent)
            .isTrue()
    }

    @Test
    @DisplayName("종목이 필요한 곳을 가리키는 알림은 종목이 있어야 하고, 중복 방지 키와 제목은 비울 수 없음")
    fun validatesDraft() {
        assertThatThrownBy { NotificationLink(NotificationTarget.STOCK_DISCLOSURES) }
            .isInstanceOf(InvalidValueException::class.java)
        assertThat(NotificationLink(NotificationTarget.PENSION_HOLDINGS).symbol).isNull()
        assertThatThrownBy { draft(dedupeKey = " ") }
            .isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy { draft(title = "") }.isInstanceOf(InvalidValueException::class.java)
    }

    private fun withChannels(kind: NotificationKind, vararg channels: NotificationChannel) =
        NotificationPreferences.DEFAULT.copy(
            channels = NotificationPreferences.DEFAULT.channels + (kind to channels.toSet())
        )

    private fun draft(dedupeKey: String = "k", title: String = "제목") =
        NotificationDraft(TradingFixtures.user, NotificationKind.FILL, dedupeKey, title)
}
