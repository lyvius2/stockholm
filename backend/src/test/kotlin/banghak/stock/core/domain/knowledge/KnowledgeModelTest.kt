package banghak.stock.core.domain.knowledge

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.support.fakes.KnowledgeFixtures
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class KnowledgeModelTest {
    private val asOf = Instant.parse("2026-12-01T00:00:00Z")

    @Test
    @DisplayName("문서는 출처가 있어야 하고, 제목과 본문이 모두 비거나 자기 자신을 정정할 수 없음")
    fun documentInvariants() {
        val news = KnowledgeFixtures.news("d1")

        assertThatThrownBy { news.copy(source = " ") }
            .isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy { news.copy(title = "", text = "") }
            .isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy { news.copy(supersedes = news.id) }
            .isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy { DocumentId("") }.isInstanceOf(InvalidValueException::class.java)
        assertThatCode { news.copy(text = "") }.doesNotThrowAnyException()
    }

    @Test
    @DisplayName("개인 범위는 주인을 갖고, 범위 값은 소유 형태에서 정해짐")
    fun corpusDecidesScope() {
        assertThat(Corpus.Public.scope).isEqualTo(KnowledgeScope.PUBLIC)
        assertThat(Corpus.Family.scope).isEqualTo(KnowledgeScope.FAMILY)
        assertThat(Corpus.Personal(KnowledgeFixtures.walter).scope).isEqualTo(KnowledgeScope.USER)
    }

    @Test
    @DisplayName("질의는 범위가 하나 이상, 건수는 1~50건, 시작 시각은 기준 시점 이전이어야 함")
    fun queryValidation() {
        val query = KnowledgeQuery("반도체", KnowledgeFixtures.walter, asOf)

        assertThat(query.scopes).containsExactly(KnowledgeScope.PUBLIC)
        assertThatThrownBy { query.copy(scopes = emptySet()) }
            .isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy { query.copy(topK = 0) }.isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy { query.copy(topK = 51) }.isInstanceOf(InvalidValueException::class.java)
        assertThatCode { query.copy(topK = 50, from = asOf) }.doesNotThrowAnyException()
        assertThatThrownBy { query.copy(from = asOf.plusMillis(1)) }
            .isInstanceOf(InvalidValueException::class.java)
    }
}
