package banghak.stock.engine.application.research

import banghak.stock.core.domain.market.Industry
import banghak.stock.core.domain.market.IndustryBoard
import banghak.stock.core.domain.market.KrShareCodes
import banghak.stock.core.domain.market.KsicDivisions
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.StockIndustry
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.CorpIndustryStorePort
import banghak.stock.core.port.StockMasterPort
import banghak.stock.core.usecase.BrowseIndustryUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 종목의 산업군 자리와 관련 종목을 서랍이 열릴 때 계산해 줌.
 * 산업군은 법인의 업종 코드(한국표준산업분류)의 중분류이고, 값은 한국거래소 일별 확정치임.
 * 일별 확정치는 하루에 한 번 바뀌므로 산업군마다 계산한 판을 한 시간 동안 기억함.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class IndustryBrowser(
    private val store: CorpIndustryStorePort,
    private val master: StockMasterPort,
    private val clock: Clock,
) : BrowseIndustryUseCase {
    private val boards = ConcurrentHashMap<String, Remembered>()

    override fun industry(symbol: Symbol): StockIndustry? {
        // 산업 분류는 국내(DART 기업개황)만 받음
        if (symbol.market != Market.KR) return null
        val issuer = issuerOf(symbol)
        val industry = store.industryCodeOf(issuer)?.let(KsicDivisions::of) ?: return null
        return boardOf(industry)?.viewOf(issuer) { master.find(it)?.name ?: it.code }
    }

    // 우선주는 보통주의 자리로 답함(일별 시세의 순위는 법인의 보통주로 매김)
    private fun issuerOf(symbol: Symbol): Symbol =
        if (master.find(symbol)?.isPreferred == true) KrShareCodes.commonShareOf(symbol) else symbol

    private fun boardOf(industry: Industry): IndustryBoard? {
        val now = clock.instant()
        boards[industry.code]
            ?.takeIf { Duration.between(it.at, now) < KEEP }
            ?.let {
                return it.board
            }
        val board = build(industry) ?: return null
        boards[industry.code] = Remembered(board, now)
        return board
    }

    private fun build(industry: Industry): IndustryBoard? {
        val days = store.recentTradingDays(RETURN_DAYS + 1)
        val asOf = days.firstOrNull() ?: return null
        return IndustryBoard(
            industry = industry,
            asOf = asOf,
            today = store.quotesOf(industry.code, asOf),
            previousDay = days.getOrNull(1)?.let { store.quotesOf(industry.code, it) }.orEmpty(),
            baseline =
                days.getOrNull(RETURN_DAYS)?.let { store.quotesOf(industry.code, it) }.orEmpty(),
        )
    }

    private class Remembered(val board: IndustryBoard, val at: Instant)

    companion object {
        private val KEEP: Duration = Duration.ofHours(1)
        private const val RETURN_DAYS = 20
    }
}
