package banghak.stock.core.usecase

import banghak.stock.core.domain.account.CredentialCheck
import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.CredentialMeta
import banghak.stock.core.domain.account.Principal
import banghak.stock.core.domain.account.SecretValue

/**
 * 공유 키 관리(admin + step-up)와 본인 토스 키 교체.
 * 키 값은 어디에도 돌려주지 않음.
 */
interface CredentialAdminUseCase {
    fun sharedCredentials(admin: Principal): List<CredentialMeta>

    /**
     * 등록할 수 있는 키 종류의 목록.
     * 최초 구동 마법사가 끝나면 마법사의 목록 경로가 닫히므로 공유 키 화면은 이것을 씀.
     */
    fun credentialKinds(admin: Principal): List<CredentialKind>

    /**
     * 검증에 성공한 값만 저장(교체)함.
     * 실패하면 옛 값을 유지함.
     */
    fun replaceShared(
        admin: Principal,
        kind: CredentialKind,
        fields: Map<String, SecretValue>,
    ): CredentialCheck

    fun deleteShared(admin: Principal, kind: CredentialKind)

    fun recheckShared(admin: Principal, kind: CredentialKind): CredentialCheck

    /**
     * 본인 토스 키를 등록·교체함.
     * step-up이 필요함.
     */
    fun replaceOwnToss(principal: Principal, fields: Map<String, SecretValue>): CredentialCheck
}
