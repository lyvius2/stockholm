package banghak.stock.engine.adapter.out.llm

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.port.PersonalDataConsentPort
import banghak.stock.shared.config.RuntimeProfiles
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component

/**
 * 개인 자료는 이 컴퓨터에서 도는 Ollama로만 보내도록 허용함.
 * 밖의 제공자는 사용자가 직접 켜기 전까지 꺼져 있는 것이 기본값임.
 */
// TODO(회원정보 화면의 제공자별 개인 자료 전송 스위치가 생기면): 사용자 설정을 읽는 구현으로 바꿀 것
@Component
@Profile(RuntimeProfiles.ENGINE)
class LocalOnlyPersonalDataConsent : PersonalDataConsentPort {
    override fun allows(userId: UserId, provider: CredentialKind): Boolean =
        provider == CredentialKind.OLLAMA
}
