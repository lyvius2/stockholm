package banghak.stock.core.domain.knowledge

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.market.Symbol

/**
 * 미국 상장 종목과 SEC 회사 식별자(CIK)의 대응.
 * EDGAR의 회사별 API(제출 목록·재무)는 티커가 아니라 CIK로 물어야 함.
 * 한 회사가 티커를 여럿 가질 수 있어(보통주·우선주) 티커마다 한 건임.
 *
 * @param cik 앞을 0으로 채운 10자리
 */
data class UsCompany(val cik: String, val symbol: Symbol, val name: String) {
    init {
        if (!CIK.matches(cik)) throw InvalidValueException("CIK 형식이 아닙니다: '$cik'")
        if (name.isBlank()) throw InvalidValueException("회사 이름이 비어 있습니다")
    }

    companion object {
        private val CIK = Regex("\\d{10}")
        private const val CIK_DIGITS = 10

        fun cikOf(number: Long): String = number.toString().padStart(CIK_DIGITS, '0')
    }
}
