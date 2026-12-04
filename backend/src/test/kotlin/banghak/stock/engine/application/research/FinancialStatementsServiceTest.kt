package banghak.stock.engine.application.research

import banghak.stock.core.domain.error.DisclosureUnavailableException
import banghak.stock.core.domain.knowledge.KrCorp
import banghak.stock.core.domain.knowledge.UsCompany
import banghak.stock.core.domain.market.FinancialStatements
import banghak.stock.core.domain.market.FinancialYear
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.StatementBasis
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.port.CorpDirectoryStorePort
import banghak.stock.core.port.FundamentalsPort
import banghak.stock.core.port.UsCompanyDirectoryStorePort
import banghak.stock.core.port.UsFundamentalsPort
import banghak.stock.support.MutableClock
import java.time.Duration
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class FinancialStatementsServiceTest {
    // 한국 시간 2026-12-03 09:00
    private val clock = MutableClock(Instant.parse("2026-12-03T00:00:00Z"))
    private val samsung = Symbol(Market.KR, "005930")
    private val requests = mutableListOf<Pair<Int, StatementBasis>>()
    private val available = mutableMapOf<Pair<Int, StatementBasis>, FinancialStatements>()
    private var failure: RuntimeException? = null
    private val source =
        object : FundamentalsPort {
            override fun annual(
                corpCode: String,
                businessYear: Int,
                basis: StatementBasis,
            ): FinancialStatements? {
                requests += businessYear to basis
                failure?.let { throw it }
                return available[businessYear to basis]
            }
        }
    private val corps =
        object : CorpDirectoryStorePort {
            override fun replace(corps: List<KrCorp>, at: Instant) = Unit

            override fun corpCodeOf(symbol: Symbol): String? =
                "00126380".takeIf { symbol == samsung }

            override fun lastSyncedAt(): Instant? = null
        }
    private val apple = Symbol(Market.US, "AAPL")
    private val usRequests = mutableListOf<String>()
    private var usStatements: FinancialStatements? = null
    private val usSource =
        object : UsFundamentalsPort {
            override fun annual(cik: String): FinancialStatements? {
                usRequests += cik
                failure?.let { throw it }
                return usStatements
            }
        }
    private val usCompanies =
        object : UsCompanyDirectoryStorePort {
            override fun replace(companies: List<UsCompany>, at: Instant) = Unit

            override fun cikOf(symbol: Symbol): String? = "0000320193".takeIf { symbol == apple }

            override fun lastSyncedAt(): Instant? = null
        }
    private val service = FinancialStatementsService(source, corps, usSource, usCompanies, clock)

    @Test
    @DisplayName("지난해 사업보고서의 연결 재무제표를 먼저 묻고, 하루 동안은 다시 묻지 않음")
    fun asksLastYearConsolidatedAndRemembers() {
        available[2025 to StatementBasis.CONSOLIDATED] =
            statements(StatementBasis.CONSOLIDATED, 2025)

        val first = service.annual(samsung)
        clock.advance(Duration.ofHours(24).minusMillis(1))
        service.annual(samsung)

        assertThat(first?.statements?.years?.single()?.year).isEqualTo(2025)
        assertThat(first?.fetchedAt).isEqualTo(Instant.parse("2026-12-03T00:00:00Z"))
        assertThat(requests).containsExactly(2025 to StatementBasis.CONSOLIDATED)

        clock.advance(Duration.ofMillis(1))
        service.annual(samsung)
        assertThat(requests).hasSize(2)
    }

    @Test
    @DisplayName("연결이 없으면 별도를, 지난해 보고서가 없으면 그 전해를 차례로 물음")
    fun fallsBackToSeparateThenEarlierYear() {
        available[2024 to StatementBasis.SEPARATE] = statements(StatementBasis.SEPARATE, 2024)

        val financials = service.annual(samsung)

        assertThat(financials?.statements?.basis).isEqualTo(StatementBasis.SEPARATE)
        assertThat(requests)
            .containsExactly(
                2025 to StatementBasis.CONSOLIDATED,
                2025 to StatementBasis.SEPARATE,
                2024 to StatementBasis.CONSOLIDATED,
                2024 to StatementBasis.SEPARATE,
            )
    }

    @Test
    @DisplayName("보고서가 없는 종목은 없다고 기억해 하루 동안 다시 묻지 않고, 식별자를 모르는 종목은 묻지 않으며 국내 원문 주소는 DART 뷰어임")
    fun remembersAbsenceAndSkipsUnknown() {
        assertThat(service.annual(samsung)).isNull()
        assertThat(service.annual(samsung)).isNull()
        assertThat(requests).hasSize(4)

        assertThat(service.annual(Symbol(Market.US, "NVDA"))).isNull()
        assertThat(service.annual(Symbol(Market.KR, "000660"))).isNull()
        assertThat(requests).hasSize(4)
        assertThat(usRequests).isEmpty()

        clock.advance(Duration.ofHours(24))
        available[2025 to StatementBasis.CONSOLIDATED] =
            statements(StatementBasis.CONSOLIDATED, 2025)
        assertThat(service.annual(samsung)?.sourceUrl)
            .isEqualTo("https://dart.fss.or.kr/dsaf001/main.do?rcpNo=20260311000001")
    }

    @Test
    @DisplayName("미국 종목은 CIK로 SEC의 연간 보고서 재무제표를 받아 하루 동안 기억하고, 원문 주소는 그 보고서의 SEC 폴더임")
    fun americanStatementsFromSec() {
        usStatements =
            statements(StatementBasis.CONSOLIDATED, 2025).copy(receiptNo = "0000320193-25-000079")

        val financials = service.annual(apple)
        service.annual(apple)

        assertThat(financials?.statements?.years?.single()?.year).isEqualTo(2025)
        assertThat(financials?.sourceUrl)
            .isEqualTo("https://www.sec.gov/Archives/edgar/data/320193/000032019325000079/")
        assertThat(usRequests).containsExactly("0000320193")
        assertThat(requests).isEmpty()
    }

    @Test
    @DisplayName("받지 못한 것은 기억하지 않아 다음에 바로 다시 시도함")
    fun doesNotRememberFailures() {
        failure = DisclosureUnavailableException("DART 장애")
        assertThatThrownBy { service.annual(samsung) }
            .isInstanceOf(DisclosureUnavailableException::class.java)

        failure = null
        available[2025 to StatementBasis.CONSOLIDATED] =
            statements(StatementBasis.CONSOLIDATED, 2025)
        assertThat(service.annual(samsung)).isNotNull()
    }

    private fun statements(basis: StatementBasis, year: Int) =
        FinancialStatements(
            basis,
            "20260311000001",
            listOf(
                FinancialYear(
                    year,
                    null,
                    null,
                    null,
                    Money.of("1", Currency.KRW),
                    null,
                    null,
                    null,
                    null,
                )
            ),
        )
}
