package banghak.stock.core.domain.identity

/**
 * admin의 권한은 회원 관리와 공유 키 관리까지임.
 * 타인의 매매 데이터에는 접근하지 못함.
 */
enum class Role {
    ADMIN,
    MEMBER,
}
