package banghak.stock.core.port

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.llm.LlmCompletion
import banghak.stock.core.domain.llm.LlmModel
import banghak.stock.core.domain.llm.LlmPurpose
import banghak.stock.core.domain.llm.LlmRequest
import banghak.stock.core.domain.llm.LlmUsage

/**
 * LLM 제공자 한 곳.
 * 제공자마다 구현이 하나씩 있고, 어느 제공자를 부를지는 경로를 아는 쪽이 정함.
 */
interface LlmPort {
    val provider: CredentialKind

    /**
     * 정해진 모델에 요청을 보내 답을 받음.
     *
     * @param model 이 제공자의 모델
     * @param request 보낼 요청
     * @return 답과 쓴 토큰 수
     * @throws banghak.stock.core.domain.error.LlmProviderException 답을 받지 못하면 발생함
     */
    fun complete(model: LlmModel, request: LlmRequest): LlmCompletion
}

/** 목적마다 시도할 모델의 순서(admin의 경로 설정). */
fun interface LlmRoutePort {
    /**
     * 앞에서부터 시도할 모델의 순서를 돌려줌.
     *
     * @param purpose 호출 목적
     * @param personaId 페르소나 발언이면 그 페르소나. 페르소나 전용 경로가 없으면 공통 경로를 돌려줌
     * @return 시도할 순서. 정해 둔 경로가 없으면 빈 목록
     */
    fun chain(purpose: LlmPurpose, personaId: String?): List<LlmModel>
}

/** 사용자가 제공자마다 정한 개인 자료 전송 허용. */
fun interface PersonalDataConsentPort {
    fun allows(userId: UserId, provider: CredentialKind): Boolean
}

/** LLM 사용 원장. */
fun interface LlmUsagePort {
    fun record(usage: LlmUsage)
}
