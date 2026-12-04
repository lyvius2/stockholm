package banghak.stock.core.usecase

import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.knowledge.DisclosureItem
import banghak.stock.core.domain.knowledge.DocType
import banghak.stock.core.domain.knowledge.DocumentId
import banghak.stock.core.domain.knowledge.KnowledgeDocument
import banghak.stock.core.domain.knowledge.KnowledgeHit
import banghak.stock.core.domain.knowledge.KnowledgeQuery
import banghak.stock.core.domain.knowledge.SymbolNews
import banghak.stock.core.domain.market.Symbol

/**
 * 지식 검색.
 * 토론·추천·리포트가 근거 자료를 찾을 때 사용함.
 */
interface SearchKnowledgeUseCase {
    fun search(query: KnowledgeQuery): List<KnowledgeHit>
}

/** 수집한 문서를 지식 저장소에 넣음. */
interface RegisterKnowledgeUseCase {
    /**
     * 문서를 원문 저장소에 기록함.
     * 색인은 뒤따라 따로 실행되므로 호출한 쪽은 색인을 기다리지 않음.
     */
    fun register(document: KnowledgeDocument)

    /** 한 출처의 공용 문서를 원문과 색인에서 모두 지움. */
    fun purgeSource(source: String)
}

/** 지식 색인 관리. */
interface MaintainKnowledgeIndexUseCase {
    /**
     * 색인 대기 중인 문서를 색인함.
     * 색인이 비어 있으면 모든 문서를 다시 대기로 돌린 뒤 색인함.
     */
    fun indexPending()

    /** 색인을 처음부터 다시 만들도록 모든 문서를 대기로 되돌림. */
    fun requestReindex()
}

/** 뉴스 수집. */
interface CollectNewsUseCase {
    /**
     * 모든 피드의 최신 기사를 받아 지식 저장소에 등록함.
     * 한 피드가 실패해도 나머지는 계속함.
     */
    fun collect()
}

/** 공시 감시. */
interface WatchDisclosuresUseCase {
    /** 어제·오늘 접수된 공시 중 처음 보는 것을 분류해 저장하고, 상장 종목의 공시는 지식 저장소에 등록함. */
    fun watch()
}

/**
 * 지금 시점의 지식 조회.
 * 화면이 종목의 최근 자료를 보이거나 사용자가 직접 검색할 때 사용함.
 */
interface BrowseKnowledgeUseCase {
    /** 한 종목에 이어진 공용 자료(공시·뉴스 등)를 최근 수집순으로 돌려줌. */
    fun recent(
        reader: UserId,
        symbol: Symbol,
        docTypes: Set<DocType>,
        limit: Int,
    ): List<KnowledgeHit>

    /** 공용·가족 자료와 [reader] 본인의 개인 자료에서 질의와 맞는 것을 찾음. */
    fun find(reader: UserId, text: String, docTypes: Set<DocType>, limit: Int): List<KnowledgeHit>
}

/** 이미 등록한 지식 문서의 본문 보강. */
interface ReviseKnowledgeUseCase {
    /**
     * 공용 문서의 본문을 바꾸고 다시 색인하게 함.
     * 처음 수집한 시각과 종목 연결은 그대로 두며, 개인·가족 문서는 바꾸지 않음.
     */
    fun replaceText(id: DocumentId, text: String)
}

/** 공시 원문 수집. */
interface CollectDisclosureBodiesUseCase {
    /**
     * 원문을 받을 차례인 공시를 한 묶음 받아 지식 문서의 본문을 채움.
     * 키가 없거나 출처가 응답하지 않으면 남은 것은 다음 실행으로 미룸.
     */
    fun collect()
}

/** 국내 법인 고유번호 대응의 갱신. */
interface SyncCorpDirectoryUseCase {
    /**
     * 마지막 갱신이 일주일을 넘겼으면 목록을 다시 받음.
     * 키가 없거나 받지 못하면 지난 대응을 그대로 둠.
     */
    fun syncIfStale()
}

/** 미국 티커와 CIK 대응의 갱신. */
interface SyncUsCompanyDirectoryUseCase {
    /**
     * 마지막 갱신이 하루를 넘겼으면 목록을 다시 받음.
     * 연락처가 없거나 받지 못하면 지난 대응을 그대로 둠.
     */
    fun syncIfStale()
}

/** 종목의 공시 목록 조회. */
interface BrowseDisclosuresUseCase {
    /**
     * 한 종목의 공시를 최근 접수순으로 돌려줌.
     * 국내 종목은 공시 감시가 모아 둔 것을 읽고, 미국 종목은 그때 SEC에서 받아 잠시 기억함.
     * 회사 번호를 모르는 미국 종목(ETF 등)은 빈 목록임.
     *
     * @throws banghak.stock.core.domain.error.SecretMissingException 미국 종목인데 SEC 연락처가 등록되지 않았으면 발생함
     * @throws banghak.stock.core.domain.error.DisclosureUnavailableException 미국 종목의 서류를 받지 못했으면 발생함
     */
    fun recent(symbol: Symbol, limit: Int): List<DisclosureItem>
}

/** 종목 서랍의 뉴스 목록. */
interface BrowseSymbolNewsUseCase {
    /**
     * 한 종목의 뉴스를 발행 시각이 늦은 순으로 돌려줌.
     * 그 종목의 기사를 받은 지 오래됐으면 먼저 종목 이름으로 새 기사를 받아 둠.
     * 새 기사를 받지 못해도 모아 둔 기사로 답함.
     */
    fun news(reader: UserId, symbol: Symbol, limit: Int): SymbolNews
}
