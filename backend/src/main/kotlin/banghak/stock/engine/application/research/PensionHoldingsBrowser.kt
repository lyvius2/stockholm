package banghak.stock.engine.application.research

import banghak.stock.core.domain.pension.PensionHoldingsReport
import banghak.stock.core.domain.pension.PensionSource
import banghak.stock.core.port.PensionHoldingsStorePort
import banghak.stock.core.usecase.BrowsePensionHoldingsUseCase
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 저장된 국민연금 보유 자료를 화면용으로 읽어 줌.
 * 설치 공용 자료라 사용자 범위가 없음.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class PensionHoldingsBrowser(private val store: PensionHoldingsStorePort) :
    BrowsePensionHoldingsUseCase {
    override fun quarterly(): PensionHoldingsReport? {
        val current = store.current(PensionSource.EDGAR_13F) ?: return null
        return PensionHoldingsReport.of(current, store.previousFor(current.dataset))
    }

    override fun annual(): PensionHoldingsReport? =
        store.current(PensionSource.ODCLOUD_ANNUAL)?.let { PensionHoldingsReport.of(it, null) }
}
