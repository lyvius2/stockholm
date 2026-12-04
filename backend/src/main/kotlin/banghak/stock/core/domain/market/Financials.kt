package banghak.stock.core.domain.market

import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.money.Percent
import java.time.Instant

/**
 * 재무제표의 작성 범위.
 * 연결이 기본이고 연결 재무제표가 없는 회사는 별도임.
 */
enum class StatementBasis {
    CONSOLIDATED,
    SEPARATE,
}

/**
 * 한 사업연도의 주요 재무 항목.
 * 회사가 표준 계정으로 적지 않은 항목은 null(금융업에는 매출액·매출총이익이 없음).
 */
data class FinancialYear(
    val year: Int,
    val revenue: Money?,
    val grossProfit: Money?,
    val operatingIncome: Money?,
    val netIncome: Money?,
    val assets: Money?,
    val liabilities: Money?,
    val equity: Money?,
    val earningsPerShare: Money?,
) {
    /** 영업이익 ÷ 매출액. */
    val operatingMargin: Percent?
        get() = ratioOf(operatingIncome, revenue)

    /** 부채총계 ÷ 자본총계. */
    val debtRatio: Percent?
        get() = ratioOf(liabilities, equity)

    /**
     * 당기순이익 ÷ 기말 자본총계.
     * 평균 자본이 아니라 기말 자본으로 나눈 값이라 공시된 ROE와 조금 다를 수 있음.
     */
    val returnOnEquity: Percent?
        get() = ratioOf(netIncome, equity)

    private fun ratioOf(part: Money?, base: Money?): Percent? =
        if (part == null || base == null || base.isZero || part.currency != base.currency) null
        else part.ratioTo(base)
}

/**
 * 한 회사의 최근 사업연도들의 재무제표.
 *
 * @param receiptNo 근거가 된 연간 보고서의 접수번호(국내는 DART 접수번호, 미국은 SEC 접수번호)
 * @param years 최근 연도부터. 한 사업보고서에 실린 당기·전기·전전기임
 */
data class FinancialStatements(
    val basis: StatementBasis,
    val receiptNo: String,
    val years: List<FinancialYear>,
) {
    /**
     * [year]의 매출액이 전년보다 얼마나 늘었는지.
     * 전년이 없거나 매출액을 모르면 null.
     */
    fun revenueGrowthOf(year: Int): Percent? {
        val current = years.firstOrNull { it.year == year }?.revenue ?: return null
        val previous = years.firstOrNull { it.year == year - 1 }?.revenue ?: return null
        if (previous.isZero || previous.currency != current.currency) return null
        return current.minus(previous).ratioTo(previous)
    }
}

/**
 * 화면에 보일 종목의 재무제표와 읽은 시각.
 *
 * @param sourceUrl 근거가 된 보고서를 여는 주소
 */
data class StockFinancials(
    val symbol: Symbol,
    val statements: FinancialStatements,
    val fetchedAt: Instant,
    val sourceUrl: String,
)
