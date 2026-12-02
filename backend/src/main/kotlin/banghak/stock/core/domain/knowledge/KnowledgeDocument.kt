package banghak.stock.core.domain.knowledge

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.market.Symbol
import java.time.Instant

/** 지식 문서 식별자. */
@JvmInline
value class DocumentId(val value: String) {
    init {
        if (value.isBlank()) throw InvalidValueException("문서 식별자가 비어 있습니다")
    }

    override fun toString(): String = value
}

/**
 * 문서가 속한 범위.
 * 공용은 설치 전체가, 개인은 본인만, 가족은 가족 구성원이 봄.
 */
enum class KnowledgeScope {
    PUBLIC,
    USER,
    FAMILY,
}

/**
 * 문서의 소유 범위.
 * 개인 문서는 반드시 주인이 있고 공용·가족 문서는 주인이 없음.
 */
sealed interface Corpus {
    val scope: KnowledgeScope

    data object Public : Corpus {
        override val scope = KnowledgeScope.PUBLIC
    }

    data object Family : Corpus {
        override val scope = KnowledgeScope.FAMILY
    }

    data class Personal(val owner: UserId) : Corpus {
        override val scope = KnowledgeScope.USER
    }
}

/**
 * 문서 유형.
 * 검색 필터와 자료 등급의 기준임.
 */
enum class DocType {
    KR_DISCLOSURE,
    US_DISCLOSURE,
    NEWS,
    COMMUNITY,
    REPORT,
    DEBATE,
    RETROSPECTIVE,
    MEMO,
    USER_MATERIAL,
    PROSPECTUS,
}

/**
 * 자료 등급.
 * S는 공시·재무 같은 사실 자료, N은 뉴스, C는 커뮤니티 글임.
 */
enum class SourceGrade {
    S,
    N,
    C,
}

/**
 * 문서와 종목을 이은 근거.
 * 제목 일치가 본문 일치보다 믿을 만하고, 공시는 제출 주체로 이음.
 */
enum class SymbolLinkBasis {
    TITLE,
    BODY,
    ISSUER,
}

data class SymbolLink(val symbol: Symbol, val basis: SymbolLinkBasis)

/**
 * 검색 대상이 되는 글 한 건(공시·뉴스·리포트·토론 기록 등).
 * 숫자 자료(시세·재무 수치)는 여기에 넣지 않음.
 *
 * @param publishedAt 출처가 말하는 발행 시각
 * @param firstSeenAt 우리가 처음 수집한 시각. 기준 시점 검색은 이 값만 믿음
 * @param isBackfilled 수집을 시작하기 전의 문서를 소급해 넣었으면 true
 * @param supersedes 이 문서가 정정하는 이전 문서
 */
data class KnowledgeDocument(
    val id: DocumentId,
    val corpus: Corpus,
    val docType: DocType,
    val grade: SourceGrade,
    val source: String,
    val title: String,
    val text: String,
    val publishedAt: Instant,
    val firstSeenAt: Instant,
    val url: String? = null,
    val links: List<SymbolLink> = emptyList(),
    val isBackfilled: Boolean = false,
    val supersedes: DocumentId? = null,
) {
    init {
        if (source.isBlank()) throw InvalidValueException("문서 출처가 비어 있습니다")
        if (title.isBlank() && text.isBlank()) throw InvalidValueException("제목과 본문이 모두 비어 있습니다")
        if (supersedes == id) throw InvalidValueException("문서가 자기 자신을 정정할 수 없습니다")
    }

    val symbols: Set<Symbol>
        get() = links.map { it.symbol }.toSet()
}
