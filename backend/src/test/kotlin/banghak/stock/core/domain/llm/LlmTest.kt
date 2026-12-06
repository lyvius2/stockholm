package banghak.stock.core.domain.llm

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.error.InvalidValueException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class LlmTest {
    @Test
    @DisplayName("LLM 제공자가 아닌 자격과 빈 모델 이름으로는 모델을 만들 수 없음")
    fun modelNeedsLlmProviderAndName() {
        assertThatThrownBy { LlmModel(CredentialKind.DART, "m") }
            .isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy { LlmModel(CredentialKind.OLLAMA, " ") }
            .isInstanceOf(InvalidValueException::class.java)
    }

    @Test
    @DisplayName("빈 글과 음수 토큰 수는 거부하고 토큰 수 0은 허용함")
    fun rejectsBlankTextAndNegativeTokens() {
        assertThatThrownBy { LlmMessage(LlmRole.USER, "  ") }
            .isInstanceOf(InvalidValueException::class.java)
        assertThatThrownBy { TokenUsage(input = -1, output = 0) }
            .isInstanceOf(InvalidValueException::class.java)
        assertThat(TokenUsage(0, 0)).isEqualTo(TokenUsage.NONE)
    }

    @Test
    @DisplayName("모든 목적은 경로 설정 화면의 카테고리 하나에 속하고 거래 판단은 매도 판단과 급등 재료 확인뿐임")
    fun purposesBelongToCategories() {
        assertThat(LlmPurpose.entries.filter { it.category == LlmCategory.TRADE_DECISION })
            .containsExactlyInAnyOrder(LlmPurpose.SELL_DECISION, LlmPurpose.SURGE_CATALYST_CHECK)
        assertThat(LlmPurpose.entries.map { it.category }.toSet())
            .containsExactlyInAnyOrder(*LlmCategory.entries.toTypedArray())
    }
}
