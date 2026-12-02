package banghak.stock.core.domain.knowledge

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.market.Symbol

/**
 * 국내 상장 법인의 공시 고유번호와 종목의 대응.
 * DART의 회사별 API(재무·배당·기업개황)는 종목코드가 아니라 고유번호로 물어야 함.
 *
 * @param corpCode DART 고유번호 8자리
 */
data class KrCorp(
    val corpCode: String,
    val symbol: Symbol,
    val name: String,
    val englishName: String,
) {
    init {
        if (!CORP_CODE.matches(corpCode)) throw InvalidValueException("고유번호 형식이 아닙니다: '$corpCode'")
        if (name.isBlank()) throw InvalidValueException("법인 이름이 비어 있습니다")
    }

    companion object {
        private val CORP_CODE = Regex("\\d{8}")
    }
}
