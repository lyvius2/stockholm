package banghak.stock.core.domain.account

import banghak.stock.core.domain.error.InvalidValueException
import java.time.LocalTime

/**
 * 알림 종류(F21 알림 설정 표의 행).
 * [isAppFixed]는 앱 안 알림을 끌 수 없는 종류, [isUrgentFixed]는 긴급을 끌 수 없는 종류임.
 * 기본값은 설계 표 그대로임.
 */
enum class NotificationKind(
    val isAppFixed: Boolean,
    val defaultMacos: Boolean,
    val defaultSlack: Boolean,
    val defaultUrgent: Boolean,
    val isUrgentFixed: Boolean = false,
    val isAdminOnly: Boolean = false,
) {
    FILL(isAppFixed = true, defaultMacos = true, defaultSlack = true, defaultUrgent = false),
    GUARDRAIL(isAppFixed = true, defaultMacos = true, defaultSlack = true, defaultUrgent = true),
    APPROVAL(isAppFixed = true, defaultMacos = true, defaultSlack = true, defaultUrgent = true),
    KILL_SWITCH(
        isAppFixed = true,
        defaultMacos = true,
        defaultSlack = true,
        defaultUrgent = true,
        isUrgentFixed = true,
    ),
    DEBATE_DONE(
        isAppFixed = false,
        defaultMacos = true,
        defaultSlack = false,
        defaultUrgent = false,
    ),
    DATA_UPDATE(
        isAppFixed = false,
        defaultMacos = false,
        defaultSlack = false,
        defaultUrgent = false,
    ),
    /** 보유·관심 종목의 새 공시. */
    DISCLOSURE(
        isAppFixed = false,
        defaultMacos = true,
        defaultSlack = false,
        defaultUrgent = false,
    ),
    REPORT(isAppFixed = false, defaultMacos = false, defaultSlack = true, defaultUrgent = false),
    KEY_ISSUE(isAppFixed = false, defaultMacos = true, defaultSlack = true, defaultUrgent = true),
    LLM_BUDGET(
        isAppFixed = false,
        defaultMacos = false,
        defaultSlack = true,
        defaultUrgent = false,
        isAdminOnly = true,
    ),
}

enum class NotificationChannel(val code: Char) {
    APP('A'),
    MACOS('M'),
    SLACK('S');

    companion object {
        fun ofCode(code: Char): NotificationChannel =
            entries.firstOrNull { it.code == code }
                ?: throw InvalidValueException("알 수 없는 알림 채널 부호입니다: $code")
    }
}

/**
 * 야간 방해 금지.
 * 켜져 있으면 [from]~[to](한국 시간) 사이에는 긴급 알림만 통과함.
 */
data class QuietHours(val isEnabled: Boolean, val from: LocalTime, val to: LocalTime) {
    /**
     * [time]이 방해 금지 시간 안이면 true.
     * 시작 시각은 포함하고 끝 시각은 포함하지 않으며, 끝이 시작보다 이르면 자정을 넘는 구간임.
     * 시작과 끝이 같으면 하루 종일임.
     */
    fun covers(time: LocalTime): Boolean =
        when {
            !isEnabled -> false
            from < to -> time >= from && time < to
            else -> time >= from || time < to
        }

    companion object {
        val DEFAULT = QuietHours(false, LocalTime.of(23, 0), LocalTime.of(7, 0))
    }
}

/**
 * 사용자별 알림 설정.
 * 끌 수 없는 칸(앱 안 고정·킬 스위치 긴급)은 [normalized]가 되돌려 놓으므로 어떤 입력도 규칙을 깨지 못함.
 */
data class NotificationPreferences(
    val channels: Map<NotificationKind, Set<NotificationChannel>>,
    val urgent: Set<NotificationKind>,
    val quietHours: QuietHours,
    val slackIncludesAmounts: Boolean,
) {
    fun channelsOf(kind: NotificationKind): Set<NotificationChannel> =
        channels[kind] ?: DEFAULT.channels.getValue(kind)

    fun isUrgent(kind: NotificationKind): Boolean = kind in urgent

    /** 고정 칸을 규칙대로 되돌리고 모든 종류의 자리를 채움. */
    fun normalized(): NotificationPreferences =
        NotificationPreferences(
            channels =
                NotificationKind.entries.associateWith { kind ->
                    val set = channelsOf(kind).toMutableSet()
                    if (kind.isAppFixed) set += NotificationChannel.APP
                    set.toSet()
                },
            urgent = NotificationKind.entries.filter { it.isUrgentFixed || it in urgent }.toSet(),
            quietHours = quietHours,
            slackIncludesAmounts = slackIncludesAmounts,
        )

    companion object {
        val DEFAULT: NotificationPreferences =
            NotificationPreferences(
                channels =
                    NotificationKind.entries.associateWith { kind ->
                        buildSet {
                            add(NotificationChannel.APP)
                            if (kind.defaultMacos) add(NotificationChannel.MACOS)
                            if (kind.defaultSlack) add(NotificationChannel.SLACK)
                        }
                    },
                urgent = NotificationKind.entries.filter { it.defaultUrgent }.toSet(),
                quietHours = QuietHours.DEFAULT,
                slackIncludesAmounts = false,
            )
    }
}

/**
 * 설정 JSON의 모양(core는 JSON 라이브러리를 쓰지 않으므로 손으로 쓰고 읽음).
 * 채널은 종류마다 부호 묶음("AMS")으로, 긴급은 종류 이름을 쉼표로 이어 적음.
 */
object NotificationPreferencesCodec {
    fun encode(preferences: NotificationPreferences): String {
        val normalized = preferences.normalized()
        val channels =
            NotificationKind.entries.joinToString(",") { kind ->
                val codes =
                    NotificationChannel.entries
                        .filter { it in normalized.channelsOf(kind) }
                        .joinToString("") { it.code.toString() }
                "\"${kind.name}\":\"$codes\""
            }
        val urgent =
            NotificationKind.entries
                .filter { normalized.isUrgent(it) }
                .joinToString(",") { it.name }
        val quiet = normalized.quietHours
        return "{\"channels\":{$channels},\"urgent\":\"$urgent\"," +
            "\"quietEnabled\":${quiet.isEnabled},\"quietFrom\":\"${quiet.from}\",\"quietTo\":\"${quiet.to}\"," +
            "\"slackIncludesAmounts\":${normalized.slackIncludesAmounts}}"
    }

    fun decode(json: String): NotificationPreferences =
        NotificationPreferences(
                channels =
                    NotificationKind.entries.associateWith { kind ->
                        val codes =
                            stringField(json, kind.name)
                                ?: return@associateWith NotificationPreferences.DEFAULT.channelsOf(
                                    kind
                                )
                        codes.map(NotificationChannel::ofCode).toSet()
                    },
                urgent =
                    (stringField(json, "urgent") ?: "")
                        .split(',')
                        .filter { it.isNotBlank() }
                        .map { name ->
                            NotificationKind.entries.firstOrNull { it.name == name }
                                ?: throw InvalidValueException("알 수 없는 알림 종류입니다: $name")
                        }
                        .toSet(),
                quietHours =
                    QuietHours(
                        isEnabled = booleanField(json, "quietEnabled"),
                        from = LocalTime.parse(stringField(json, "quietFrom") ?: "23:00"),
                        to = LocalTime.parse(stringField(json, "quietTo") ?: "07:00"),
                    ),
                slackIncludesAmounts = booleanField(json, "slackIncludesAmounts"),
            )
            .normalized()

    private fun stringField(json: String, name: String): String? =
        Regex("\"$name\"\\s*:\\s*\"([^\"]*)\"").find(json)?.groupValues?.get(1)

    private fun booleanField(json: String, name: String): Boolean =
        when (Regex("\"$name\"\\s*:\\s*(true|false)").find(json)?.groupValues?.get(1)) {
            "true" -> true
            "false" -> false
            else -> throw InvalidValueException("알림 설정에 $name 항목이 없습니다")
        }
}
