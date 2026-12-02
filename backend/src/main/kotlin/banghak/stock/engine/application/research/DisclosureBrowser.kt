package banghak.stock.engine.application.research

import banghak.stock.core.domain.knowledge.DisclosureListing
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.DisclosureStorePort
import banghak.stock.core.usecase.BrowseDisclosuresUseCase
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 공시 감시가 저장한 공시를 종목별로 읽어 줌.
 * 공시는 설치 공용 자료라 사용자 범위가 없음.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class DisclosureBrowser(private val store: DisclosureStorePort) : BrowseDisclosuresUseCase {
    override fun recent(symbol: Symbol, limit: Int): List<DisclosureListing> {
        // 공시 감시는 국내(DART)만 모음
        if (symbol.market != Market.KR) return emptyList()
        val disclosures = store.ofStock(symbol.code, limit.coerceIn(1, MAX_LIMIT))
        // 한 공시를 고친 정정본이 여럿이면 가장 먼저 나온 것이 그 공시를 직접 고친 것임
        val correctionOf =
            store
                .correctionsOf(disclosures.map { it.entry.receiptNo })
                .sortedBy { it.entry.receiptNo }
                .groupBy { it.supersedes }
                .mapValues { it.value.first().entry }
        return disclosures.map { DisclosureListing(it, correctionOf[it.entry.receiptNo]) }
    }

    companion object {
        private const val MAX_LIMIT = 100
    }
}
