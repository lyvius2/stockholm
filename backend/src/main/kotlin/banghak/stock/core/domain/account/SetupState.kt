package banghak.stock.core.domain.account

import banghak.stock.core.domain.error.IllegalSetupTransitionException

/**
 * 설치 단위 최초 구동 상태.
 * 상태는 한 칸씩 앞으로만 전이함.
 * COMPLETE 전에는 `/setup/…`와 헬스 체크 외 모든 로컬 API가 닫혀 있음.
 */
enum class SetupState {
    NOT_STARTED,
    ADMIN_CREATED,
    SHARED_KEYS_DONE,
    TOSS_DECIDED,
    COMPLETE;

    val isComplete: Boolean
        get() = this == COMPLETE

    fun next(): SetupState =
        entries.getOrNull(ordinal + 1)
            ?: throw IllegalSetupTransitionException("${this}의 다음 상태가 없습니다")

    /** 정확히 다음 상태로만 갈 수 있음. */
    fun advanceTo(target: SetupState): SetupState {
        if (target != next())
            throw IllegalSetupTransitionException("$this 상태에서 $target 상태로 갈 수 없습니다")
        return target
    }

    fun requireAtLeast(minimum: SetupState) {
        if (ordinal < minimum.ordinal)
            throw IllegalSetupTransitionException("$minimum 이후에만 할 수 있습니다(현재 $this)")
    }

    fun requireExactly(expected: SetupState) {
        if (this != expected)
            throw IllegalSetupTransitionException("$expected 상태에서만 할 수 있습니다(현재 $this)")
    }
}
