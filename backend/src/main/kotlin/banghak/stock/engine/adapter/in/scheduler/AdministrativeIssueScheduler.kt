package banghak.stock.engine.adapter.`in`.scheduler

import banghak.stock.core.usecase.RefreshAdministrativeIssuesUseCase
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * 관리종목 지정 현황이 오래됐는지 자주 확인함.
 * 확인은 메모리 비교라 가볍고, 받지 못했을 때는 다음 확인에서 다시 시도함.
 */
@Component
@Profile(RuntimeProfiles.ENGINE)
class AdministrativeIssueScheduler(private val refresh: RefreshAdministrativeIssuesUseCase) {
    @Scheduled(
        initialDelayString = "\${stockholm.administrative-issues.initial-delay:PT30S}",
        fixedDelayString = "\${stockholm.administrative-issues.check-interval:PT10M}",
    )
    fun refreshIfStale() = refresh.refreshIfStale()
}
