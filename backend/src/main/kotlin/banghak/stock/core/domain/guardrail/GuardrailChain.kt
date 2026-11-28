package banghak.stock.core.domain.guardrail

/**
 * 규칙을 전부 돌리고 위반과 노트를 모음.
 * 순서는 이름순으로 고정해 로그가 늘 같은 차례로 남음.
 * 첫 위반에서 멈추지 않으므로 화면이 위반 목록 전체를 표시할 수 있음.
 */
class GuardrailChain(rules: List<Guardrail>) {
    private val rules = rules.sortedBy { it.name }

    fun evaluate(context: GuardrailContext): GuardrailVerdict =
        GuardrailVerdict.of(rules.filter { it.appliesTo(context.intent) }.map { it.check(context) })
}
