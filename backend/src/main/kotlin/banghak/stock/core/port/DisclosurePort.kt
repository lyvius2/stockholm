package banghak.stock.core.port

import banghak.stock.core.domain.knowledge.BodyStatus
import banghak.stock.core.domain.knowledge.DisclosureBody
import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import banghak.stock.core.domain.knowledge.UsFiling
import java.time.Instant
import java.time.LocalDate

/**
 * 공시 목록의 한 쪽.
 *
 * @param totalCount 조회 기간 전체의 공시 수. 지난번과 같으면 새 공시가 없다는 뜻임
 */
data class DisclosurePage(
    val entries: List<KrDisclosureEntry>,
    val totalCount: Int,
    val totalPages: Int,
)

/** 국내 공시 목록의 출처. */
interface DisclosurePort {
    /**
     * 접수일이 [from]부터 [to]까지인 전체 회사의 공시를 쪽 단위로 받음.
     *
     * @param page 1부터 시작하는 쪽 번호
     * @throws banghak.stock.core.domain.error.SecretMissingException 공시 출처의 키가 등록되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 받지 못했으면 발생함
     */
    fun list(from: LocalDate, to: LocalDate, page: Int): DisclosurePage
}

/** 국내 공시 원문의 출처. */
interface DisclosureDocumentPort {
    /**
     * 공시 원문을 받아 글로 풀어 돌려줌.
     * 정기보고서는 숫자가 대부분인 표를 빼고 돌려줌.
     *
     * @return 원문의 절들. 출처에 원문 파일이 없으면 null
     * @throws banghak.stock.core.domain.error.SecretMissingException 공시 출처의 키가 등록되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 받지 못했으면 발생함
     */
    fun body(entry: KrDisclosureEntry): DisclosureBody?
}

/**
 * 원문을 아직 받지 않은 공시를 고르는 조건.
 *
 * @param categories 원문을 받는 분류
 * @param retryBefore 받지 못했던 공시는 마지막 시도가 이 시각보다 앞일 때만 다시 고름
 */
data class BodyBacklogQuery(
    val categories: Set<DisclosureCategory>,
    val retryBefore: Instant,
    val limit: Int,
)

/**
 * 수집한 공시의 저장소.
 * 설치 공용이며 동기화하지 않음.
 */
interface DisclosureStorePort {
    /** 주어진 접수번호 중 이미 저장한 것. */
    fun known(receiptNos: Collection<String>): Set<String>

    fun save(disclosure: KrDisclosure)

    /**
     * 저장한 공시 중 가장 늦은 접수일.
     * 하나도 없으면 null.
     */
    fun latestReceivedOn(): LocalDate?

    /**
     * 한 회사가 낸 공시 전체.
     * 정정본의 원본을 찾는 데 사용함.
     */
    fun ofCorp(corpCode: String): List<KrDisclosure>

    /** 한 종목의 공시를 최근 접수순으로 [limit]건까지. */
    fun ofStock(stockCode: String, limit: Int): List<KrDisclosure>

    /** 주어진 접수번호의 공시를 고친 정정본들. */
    fun correctionsOf(receiptNos: Collection<String>): List<KrDisclosure>

    /**
     * 아직 분류되지 않은 공시 전체.
     * 규칙 표에 유형을 더했을 때 다시 분류하는 데 사용함.
     */
    fun unclassified(): List<KrDisclosure>

    /** 주어진 접수번호의 공시들을 [category]로 다시 분류함. */
    fun recategorize(receiptNos: Collection<String>, category: DisclosureCategory)

    /**
     * 원문을 받을 차례인 상장 종목의 공시를 최근 접수순으로 돌려줌.
     * 한 번도 받아 보지 않은 것과, 받지 못했지만 다시 받을 때가 된 것이 나옴.
     */
    fun awaitingBody(query: BodyBacklogQuery): List<KrDisclosure>

    /** 원문을 받아 본 결과를 적고 시도 횟수를 하나 올림. */
    fun recordBody(receiptNo: String, status: BodyStatus, at: Instant)
}

/** 미국 상장사의 SEC 제출 서류 목록의 출처. */
interface UsFilingPort {
    /**
     * 한 회사가 최근에 낸 서류를 최신순으로 받음.
     *
     * @param cik SEC의 회사 번호(10자리)
     * @throws banghak.stock.core.domain.error.SecretMissingException SEC 연락처가 등록되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 받지 못했으면 발생함
     */
    fun recent(cik: String): List<UsFiling>
}
