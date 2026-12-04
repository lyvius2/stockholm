package banghak.stock.engine.application.research

import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.market.FinancialStatements
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.StatementBasis
import banghak.stock.core.domain.market.StockFinancials
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.CorpDirectoryStorePort
import banghak.stock.core.port.FundamentalsPort
import banghak.stock.core.port.UsCompanyDirectoryStorePort
import banghak.stock.core.port.UsFundamentalsPort
import banghak.stock.core.usecase.BrowseFinancialsUseCase
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Service

/**
 * 종목의 재무제표를 서랍이 열릴 때 받아 하루 동안 기억함.
 * 연간 보고서는 한 해에 한 번 나오므로 종목마다 하루 한 번만 출처를 부름.
 * 국내는 DART의 사업보고서, 미국은 SEC의 연간 보고서(10-K)에서 받음.
 * 받지 못한 것은 기억하지 않아 다음에 다시 시도함.
 */
@Service
@Profile(RuntimeProfiles.ENGINE)
class FinancialStatementsService(
    private val source: FundamentalsPort,
    private val corps: CorpDirectoryStorePort,
    private val usSource: UsFundamentalsPort,
    private val usCompanies: UsCompanyDirectoryStorePort,
    private val clock: Clock,
) : BrowseFinancialsUseCase {
    private val remembered = ConcurrentHashMap<Symbol, Remembered>()

    override fun annual(symbol: Symbol): StockFinancials? {
        val now = clock.instant()
        remembered[symbol]
            ?.takeIf { Duration.between(it.at, now) < KEEP }
            ?.let {
                return it.found?.let { found ->
                    StockFinancials(symbol, found.statements, it.at, found.sourceUrl)
                }
            }
        val found =
            when (symbol.market) {
                Market.KR -> domesticOf(symbol)
                Market.US -> americanOf(symbol)
            }
        remembered[symbol] = Remembered(found, now)
        return found?.let { StockFinancials(symbol, it.statements, now, it.sourceUrl) }
    }

    private fun domesticOf(symbol: Symbol): Found? {
        val corpCode = corps.corpCodeOf(symbol) ?: return null
        return latestOf(corpCode)?.let { Found(it, KrDisclosure.viewerUrlOf(it.receiptNo)) }
    }

    private fun americanOf(symbol: Symbol): Found? {
        val cik = usCompanies.cikOf(symbol) ?: return null
        return usSource
            .annual(cik)
            ?.takeIf { it.years.isNotEmpty() }
            ?.let {
                Found(it, secFolderOf(cik, it.receiptNo))
            }
    }

    // SEC 사이트에서 그 보고서의 파일 목록을 여는 주소
    private fun secFolderOf(cik: String, accessionNo: String): String =
        "$SEC_ARCHIVES/${cik.trimStart('0')}/${accessionNo.replace("-", "")}/"

    // 사업보고서는 이듬해 3월쯤 나오므로 지난해 것이 아직 없으면 그 전해 것을 봄.
    // 연결 재무제표가 없는 회사(종속회사가 없음)는 별도 재무제표를 봄
    private fun latestOf(corpCode: String): FinancialStatements? {
        val lastYear = clock.instant().atZone(SEOUL).year - 1
        return (lastYear downTo lastYear - 1).firstNotNullOfOrNull { year ->
            StatementBasis.entries.firstNotNullOfOrNull { basis ->
                source.annual(corpCode, year, basis)?.takeIf { it.years.isNotEmpty() }
            }
        }
    }

    private class Found(val statements: FinancialStatements, val sourceUrl: String)

    private class Remembered(val found: Found?, val at: java.time.Instant)

    companion object {
        private val KEEP: Duration = Duration.ofHours(24)
        private val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
        private const val SEC_ARCHIVES = "https://www.sec.gov/Archives/edgar/data"
    }
}
