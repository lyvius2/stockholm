package banghak.stock.core.usecase

import banghak.stock.core.domain.account.CredentialCheck
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.LlmPreset
import banghak.stock.core.domain.account.SecretValue
import banghak.stock.core.domain.account.SetupProgress
import banghak.stock.core.domain.account.TossDecision
import banghak.stock.core.domain.account.TotpEnrollment
import banghak.stock.core.domain.identity.UserId

/**
 * 최초 구동 마법사.
 * 상태 전이는 이 usecase만 함.
 * 순서는 ① createAdmin → confirmAdminTotp, ② registerSharedCredential… → finishSharedKeys, ③
 * registerTossCredential?
 * → decideToss, ④ complete임.
 */
interface SetupWizardUseCase {
    fun progress(): SetupProgress

    /**
     * NOT_STARTED 상태에서만 부를 수 있음.
     * admin 계정을 만들고 TOTP 등록을 시작함.
     * 상태는 TOTP 확인 뒤에 바뀜.
     */
    fun createAdmin(command: CreateAdminCommand): AdminCreated

    /**
     * admin의 첫 TOTP 코드를 확인함.
     * 맞으면 ADMIN_CREATED로 바뀜.
     */
    fun confirmAdminTotp(code: String): SetupProgress

    /**
     * ADMIN_CREATED 이후 ②~④ 단계에 붙일 짧은 세션 토큰을 발급함.
     * 토큰 원문은 이 응답에만 있음.
     */
    fun issueWizardSession(): String

    /**
     * 앱을 껐다 켜서 마법사 세션이 없을 때 admin 비밀번호와 TOTP로 다시 여는 경로임.
     * 실패 정책은 로그인과 같음.
     */
    fun reopenWizardSession(password: CharArray, totpCode: String): String

    /**
     * 공유 키를 검증해 성공한 값만 저장함.
     * ADMIN_CREATED 이후 COMPLETE 전까지 부를 수 있음.
     */
    fun registerSharedCredential(
        kind: CredentialKind,
        fields: Map<String, SecretValue>,
    ): CredentialCheck

    /** LLM 1개 이상과 DART가 검증되어야 SHARED_KEYS_DONE으로 바뀜. */
    fun finishSharedKeys(preset: LlmPreset): SetupProgress

    /**
     * admin 본인의 토스 키를 검증해 저장함.
     * SHARED_KEYS_DONE 이후에 부를 수 있음.
     */
    fun registerTossCredential(fields: Map<String, SecretValue>): CredentialCheck

    /**
     * REGISTERED는 토스 키가 검증되어 있어야 함.
     * LATER는 조회 제한 모드로 시작함.
     * 완료되면 TOSS_DECIDED로 바뀜.
     */
    fun decideToss(decision: TossDecision): SetupProgress

    /**
     * TOSS_DECIDED에서 COMPLETE로 바꿈.
     * 이후 마법사 API는 닫힘.
     */
    fun complete(): SetupProgress
}

/** 비밀번호는 호출자가 다 쓴 뒤 지움. */
class CreateAdminCommand(
    val displayName: String,
    val password: CharArray,
    val passwordConfirmation: CharArray,
) {
    override fun toString(): String = "CreateAdminCommand(displayName=$displayName)"
}

data class AdminCreated(val userId: UserId, val totp: TotpEnrollment)
