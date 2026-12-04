package banghak.stock.core.port

import banghak.stock.core.domain.market.DividendDecision
import banghak.stock.core.domain.market.FinancialStatements
import banghak.stock.core.domain.market.StatementBasis
import banghak.stock.core.domain.market.Symbol
import java.time.Instant
import java.time.LocalDate

/** 재무제표의 출처. */
interface FundamentalsPort {
    /**
     * 한 법인의 [businessYear] 사업보고서에 실린 재무제표(당기·전기·전전기).
     * 그 연도의 보고서가 아직 없거나 그 작성 범위의 재무제표가 없으면 null.
     *
     * @param corpCode 출처에서의 법인 식별자(DART 고유번호)
     * @throws banghak.stock.core.domain.error.SecretMissingException 출처의 키가 등록되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 받지 못했으면 발생함
     */
    fun annual(corpCode: String, businessYear: Int, basis: StatementBasis): FinancialStatements?
}

/** 배당 결정 공시 한 건을 가리키는 값. */
data class DividendReceipt(val receiptNo: String, val receivedOn: LocalDate)

/**
 * 배당 결정 공시를 찾을 범위.
 *
 * @param corpCode 출처에서의 법인 식별자(DART 고유번호)
 */
data class DividendReceiptQuery(val corpCode: String, val from: LocalDate, val to: LocalDate)

/** 공시 목록 한 쪽에서 고른 배당 결정 공시. */
data class DividendReceiptPage(val receipts: List<DividendReceipt>, val totalPages: Int)

/**
 * 배당 결정 공시의 출처.
 * 구조화된 배당 결정 자료가 없어 공시 목록에서 찾고 원문에서 읽음.
 */
interface DividendDisclosurePort {
    /**
     * 한 법인이 기간 안에 낸 현금·현물배당 결정 공시(정정 포함)를 공시 목록의 한 쪽에서 고름.
     * 목록의 쪽은 다른 공시와 섞여 있어 한 쪽에 배당 결정이 없을 수도 있음.
     *
     * @param page 1부터 시작하는 쪽 번호
     * @return 그 쪽에서 고른 배당 결정 공시와 목록의 전체 쪽 수
     * @throws banghak.stock.core.domain.error.SecretMissingException 출처의 키가 등록되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 받지 못했으면 발생함
     */
    fun receiptPage(query: DividendReceiptQuery, page: Int): DividendReceiptPage

    /**
     * 공시 원문에서 배당 내용을 읽음.
     * 원문이 없거나 배당기준일을 읽지 못하면 배당기준일이 null인 결정을 돌려줌.
     *
     * @param receipt 읽을 공시
     * @return 공시에서 읽은 배당 결정
     * @throws banghak.stock.core.domain.error.SecretMissingException 출처의 키가 등록되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 받지 못했으면 발생함
     */
    fun decision(receipt: DividendReceipt): DividendDecision
}

/**
 * 읽은 배당 결정의 저장소.
 * 설치 공용 캐시이며 같은 공시를 다시 받지 않기 위함임.
 */
interface DividendStorePort {
    /** 한 법인의 저장된 배당 결정 전부(읽지 못한 것 포함). */
    fun decisionsOf(corpCode: String): List<DividendDecision>

    fun save(corpCode: String, decision: DividendDecision, at: Instant)
}

/** 미국 종목 재무제표의 출처. */
interface UsFundamentalsPort {
    /**
     * 한 회사의 최근 연간 보고서들에 실린 재무제표(최근 회계연도부터 세 해까지).
     * 연간 보고서가 없거나 표준 항목으로 적지 않은 회사면 null.
     *
     * @param cik 출처에서의 회사 식별자(SEC CIK)
     * @throws banghak.stock.core.domain.error.SecretMissingException 출처에 밝힐 연락처가 설정되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 받지 못했으면 발생함
     */
    fun annual(cik: String): FinancialStatements?
}

/** 미국 종목 배당 내역의 출처. */
interface UsDividendPort {
    /**
     * 종목의 배당 내역을 배당락일이 늦은 것부터 돌려줌.
     * 배당기준일이 없는 줄은 배당락일을 기준일로 삼고, 달러가 아닌 배당은 넣지 않음.
     *
     * @throws banghak.stock.core.domain.error.SecretMissingException 출처의 키가 등록되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.MarketDataUnavailableException 받지 못했거나 호출 한도를 넘었으면
     * 발생함
     */
    fun decisions(symbol: Symbol): List<DividendDecision>
}
