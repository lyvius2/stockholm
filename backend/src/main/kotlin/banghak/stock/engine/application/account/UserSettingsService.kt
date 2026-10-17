package banghak.stock.engine.application.account

import banghak.stock.core.domain.account.ChartView
import banghak.stock.core.domain.account.LastViewedStock
import banghak.stock.core.domain.account.LayoutView
import banghak.stock.core.domain.account.NotificationPreferences
import banghak.stock.core.domain.account.NotificationPreferencesCodec
import banghak.stock.core.domain.account.PanelView
import banghak.stock.core.domain.account.UserSetting
import banghak.stock.core.domain.account.UserSettingCodec
import banghak.stock.core.domain.account.UserSettingKey
import banghak.stock.core.domain.eventlog.UserSettingChanged
import banghak.stock.core.domain.identity.DeviceId
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.EventStore
import banghak.stock.core.port.UserSettingsPort
import banghak.stock.core.usecase.ChartViewSettingUseCase
import banghak.stock.core.usecase.LayoutViewSettingUseCase
import banghak.stock.core.usecase.LookupUserSettingsUseCase
import banghak.stock.core.usecase.NotificationPreferencesUseCase
import banghak.stock.core.usecase.PanelViewSettingUseCase
import banghak.stock.core.usecase.RecordLastViewedStockUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.Instant
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/** 사용자 설정을 이벤트(동기화 대상)와 projection 에 같은 트랜잭션으로 남김. */
@Service
@Profile(RuntimeProfiles.ENGINE)
class UserSettingsService(
    private val settings: UserSettingsPort,
    private val events: EventStore,
    private val clock: Clock,
) :
    RecordLastViewedStockUseCase,
    LookupUserSettingsUseCase,
    ChartViewSettingUseCase,
    PanelViewSettingUseCase,
    LayoutViewSettingUseCase,
    NotificationPreferencesUseCase {
    @Transactional
    override fun record(userId: UserId, deviceId: DeviceId, symbol: Symbol, viewedAt: Instant) =
        change(
            userId,
            deviceId,
            UserSettingKey.LAST_VIEWED_STOCK,
            UserSettingCodec.lastViewedStock(LastViewedStock(symbol, viewedAt)),
        )

    @Transactional(readOnly = true)
    override fun lastViewedStock(userId: UserId): LastViewedStock? =
        settings.find(userId, UserSettingKey.LAST_VIEWED_STOCK)?.let {
            UserSettingCodec.parseLastViewedStock(it.value)
        }

    @Transactional(readOnly = true)
    override fun defaultMarket(userId: UserId): Market =
        settings.find(userId, UserSettingKey.DEFAULT_MARKET)?.let {
            UserSettingCodec.parseDefaultMarket(it.value)
        } ?: Market.KR

    @Transactional(readOnly = true)
    override fun chartView(userId: UserId): ChartView =
        settings.find(userId, UserSettingKey.CHART_VIEW)?.let {
            UserSettingCodec.parseChartView(it.value)
        } ?: ChartView.DEFAULT

    @Transactional
    override fun saveChartView(userId: UserId, deviceId: DeviceId, view: ChartView) =
        change(userId, deviceId, UserSettingKey.CHART_VIEW, UserSettingCodec.chartView(view))

    @Transactional(readOnly = true)
    override fun panelView(userId: UserId): PanelView =
        settings.find(userId, UserSettingKey.PANEL_VIEW)?.let {
            UserSettingCodec.parsePanelView(it.value)
        } ?: PanelView.DEFAULT

    @Transactional
    override fun savePanelView(userId: UserId, deviceId: DeviceId, view: PanelView) =
        change(userId, deviceId, UserSettingKey.PANEL_VIEW, UserSettingCodec.panelView(view))

    @Transactional(readOnly = true)
    override fun layoutView(userId: UserId): LayoutView =
        settings.find(userId, UserSettingKey.LAYOUT_VIEW)?.let {
            UserSettingCodec.parseLayoutView(it.value)
        } ?: LayoutView.DEFAULT

    @Transactional
    override fun saveLayoutView(userId: UserId, deviceId: DeviceId, view: LayoutView) =
        change(userId, deviceId, UserSettingKey.LAYOUT_VIEW, UserSettingCodec.layoutView(view))

    @Transactional(readOnly = true)
    override fun notificationPreferences(userId: UserId): NotificationPreferences =
        settings.find(userId, UserSettingKey.NOTIFICATIONS)?.let {
            NotificationPreferencesCodec.decode(it.value)
        } ?: NotificationPreferences.DEFAULT

    @Transactional
    override fun saveNotificationPreferences(
        userId: UserId,
        deviceId: DeviceId,
        preferences: NotificationPreferences,
    ) =
        change(
            userId,
            deviceId,
            UserSettingKey.NOTIFICATIONS,
            NotificationPreferencesCodec.encode(preferences),
        )

    private fun change(userId: UserId, deviceId: DeviceId, key: UserSettingKey, value: String) {
        val now = clock.instant()
        settings.save(UserSetting(userId, key, value, now), deviceId)
        events.append(userId, deviceId, listOf(UserSettingChanged(key.name, value)), now)
    }
}
