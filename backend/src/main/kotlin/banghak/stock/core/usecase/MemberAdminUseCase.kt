package banghak.stock.core.usecase

import banghak.stock.core.domain.account.Principal
import banghak.stock.core.domain.account.TotpEnrollment
import banghak.stock.core.domain.account.UserSummary
import banghak.stock.core.domain.identity.UserId

/**
 * 회원 관리(admin + step-up).
 * admin은 자기 자신을 정지하지 못하며, admin이 0명이 되는 일은 없음.
 */
interface MemberAdminUseCase {
    fun members(admin: Principal): List<UserSummary>

    /**
     * 남은 자리가 있어야 발급함.
     * 코드는 이 응답에만 있고 24시간 동안 1회만 쓸 수 있음.
     */
    fun issueRegistrationCode(admin: Principal): String

    fun suspend(admin: Principal, target: UserId)

    fun resume(admin: Principal, target: UserId)

    /**
     * 그 사용자의 토스 키를 Keychain에서 지움.
     * 다음 로그인 때 다시 입력하게 됨.
     */
    fun deleteTossCredential(admin: Principal, target: UserId)

    /** 트랜잭션 하나로 역할을 맞바꿈. */
    fun transferAdmin(admin: Principal, target: UserId)

    /**
     * 등록 코드로 구성원을 가입시킴.
     * 세션 없이 호출됨.
     * TOTP를 확인한 뒤에야 로그인할 수 있음.
     */
    fun register(command: RegisterMemberCommand): MemberRegistered

    fun confirmMemberTotp(userId: UserId, code: String)
}

class RegisterMemberCommand(
    val registrationCode: String,
    val displayName: String,
    val password: CharArray,
    val passwordConfirmation: CharArray,
) {
    override fun toString(): String = "RegisterMemberCommand(displayName=$displayName)"
}

data class MemberRegistered(val userId: UserId, val totp: TotpEnrollment)
