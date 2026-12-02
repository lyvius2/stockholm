package banghak.stock.core.port

import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import banghak.stock.core.domain.knowledge.UsFiling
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
