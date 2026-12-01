package banghak.stock.engine.application.market

import banghak.stock.core.domain.error.MarketDataUnavailableException
import banghak.stock.core.domain.market.AdministrativeIssues
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.AdministrativeIssuePort
import banghak.stock.core.usecase.LookupAdministrativeIssueUseCase
import banghak.stock.core.usecase.RefreshAdministrativeIssuesUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.Duration
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 관리종목 지정 현황의 사본을 메모리에 들고 주기적으로 다시 받음.
 * 사본이 없거나 오래되면 모름으로 답하므로, 데몬을 막 켰거나 출처에 닿지 않는 동안 자동 매수는 국내 종목을 제외함.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class AdministrativeIssueService(
    private val source: AdministrativeIssuePort,
    private val clock: Clock,
) : RefreshAdministrativeIssuesUseCase, LookupAdministrativeIssueUseCase {
    @Volatile private var snapshot: AdministrativeIssues? = null

    override fun refreshIfStale() {
        val current = snapshot
        if (current != null && isRecent(current)) return
        try {
            val fetched = source.fetch()
            snapshot = fetched
            log.info(
                "관리종목 지정 현황을 받았다(종목 {}개 중 관리종목 {}개)",
                fetched.listed.size,
                fetched.administrative.size,
            )
        } catch (e: MarketDataUnavailableException) {
            log.warn("관리종목 지정 현황을 받지 못했다({}): {}", e::class.simpleName, e.message)
        }
    }

    override fun isAdministrative(symbol: Symbol): Boolean? =
        snapshot?.isAdministrative(symbol, clock.instant())

    private fun isRecent(issues: AdministrativeIssues): Boolean =
        Duration.between(issues.fetchedAt, clock.instant()) < REFRESH_INTERVAL

    companion object {
        // 파일은 하루 한 번(저녁) 바뀌고 지정은 다음 거래일부터 적용되므로 여섯 시간마다 받으면 충분함
        private val REFRESH_INTERVAL: Duration = Duration.ofHours(6)
        private val log = LoggerFactory.getLogger(AdministrativeIssueService::class.java)
    }
}
