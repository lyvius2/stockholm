package banghak.stock.core.usecase

import banghak.stock.core.domain.llm.LlmRequest
import banghak.stock.core.domain.llm.LlmResponse

/**
 * 목적에 맞는 LLM에 물어 답을 받음.
 * 토론·추천·리포트는 이 usecase만 부르고 제공자와 모델을 알지 못함.
 * 답은 글일 뿐이며 주문 파라미터로 바로 쓰지 않음.
 */
fun interface CompleteLlmUseCase {
    /**
     * 경로의 순서대로 시도해 처음 얻은 답을 돌려줌.
     *
     * @param request 목적·등급·보낼 글
     * @return 답과 답한 모델, 거친 경로
     * @throws banghak.stock.core.domain.error.LlmUnavailableException 쓸 수 있는 경로가 모두 답하지 못하면 발생함
     */
    fun complete(request: LlmRequest): LlmResponse
}
