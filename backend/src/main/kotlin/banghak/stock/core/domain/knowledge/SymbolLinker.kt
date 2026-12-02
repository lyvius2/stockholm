package banghak.stock.core.domain.knowledge

import banghak.stock.core.domain.market.Symbol

/**
 * 글에 나온 종목 이름으로 문서와 종목을 이음.
 * 뉴스에는 종목코드가 없으므로 이름이 글자 그대로 나오는지로 판단함.
 * 긴 이름부터 맞춰, 다른 이름을 품은 이름(`LG전자`와 `LG`)은 긴 쪽에만 이어지게 함.
 * 일반 명사와 같은 종목 이름은 잘못 이어질 수 있으므로 연결 근거를 함께 남김.
 *
 * @param names 종목 이름과 종목. 한 글자 이름은 쓰지 않음
 */
class SymbolLinker(names: Map<String, Symbol>) {
    private val longestFirst: List<Pair<String, Symbol>> =
        names.entries
            .filter { it.key.length >= MIN_NAME_LENGTH }
            .sortedWith(
                compareByDescending<Map.Entry<String, Symbol>> { it.key.length }.thenBy { it.key }
            )
            .map { it.key to it.value }

    /** 제목에 나온 종목은 제목 근거로, 요약에만 나온 종목은 본문 근거로 이음. */
    fun link(title: String, body: String): List<SymbolLink> {
        val inTitle = symbolsIn(title)
        val inBodyOnly = symbolsIn(body) - inTitle
        return inTitle.map { SymbolLink(it, SymbolLinkBasis.TITLE) } +
            inBodyOnly.map { SymbolLink(it, SymbolLinkBasis.BODY) }
    }

    private fun symbolsIn(text: String): Set<Symbol> {
        val remaining = StringBuilder(text)
        val found = linkedSetOf<Symbol>()
        longestFirst.forEach { (name, symbol) -> if (consume(remaining, name)) found += symbol }
        return found
    }

    // 맞은 자리를 지워, 더 짧은 이름이 같은 자리에서 다시 맞지 않게 함
    private fun consume(text: StringBuilder, name: String): Boolean {
        var at = text.indexOf(name)
        val isFound = at >= 0
        while (at >= 0) {
            text.replace(at, at + name.length, MASK.repeat(name.length))
            at = text.indexOf(name, at + name.length)
        }
        return isFound
    }

    companion object {
        private const val MIN_NAME_LENGTH = 2
        private const val MASK = "\u0000"
    }
}
