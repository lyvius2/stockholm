package banghak.stock.core.domain.asset

import banghak.stock.core.domain.error.InvalidValueException
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import java.time.Instant

/** 금융결제원이 알려 주는 계좌 종류. */
enum class AssetKind(val group: AssetGroup) {
    DEPOSIT(AssetGroup.CASH),
    SAVINGS(AssetGroup.CASH),
    SECURITIES(AssetGroup.INVESTMENT),
    FUND(AssetGroup.INVESTMENT),
    CARD(AssetGroup.DEBT),
    INSURANCE(AssetGroup.INVESTMENT),
    LOAN(AssetGroup.DEBT),
    OTHER(AssetGroup.OTHER),
}

/**
 * 요약 칸을 나누는 묶음.
 * 보험은 해약환급금을 투자 묶음으로 분류함.
 */
enum class AssetGroup {
    CASH,
    INVESTMENT,
    DEBT,
    OTHER,
}

/**
 * 외부 기관의 계좌 하나.
 * [maskedAccount]는 `****1234` 꼴(끝 4자리만)이며 계좌번호 원문은 어디에도 저장하지 않음.
 * [balance]는 조회 동의가 없는 계좌면 null임.
 */
data class ExternalAsset(
    val institution: String,
    val maskedAccount: String,
    val kind: AssetKind,
    val balance: Money?,
    val asOf: Instant,
) {
    init {
        if (institution.isBlank()) throw InvalidValueException("기관 이름이 비어 있습니다")
        if (!MASKED.matches(maskedAccount)) throw InvalidValueException("계좌번호는 끝 4자리만 남긴 형태여야 합니다")
    }

    companion object {
        private const val MASK = "****"
        private const val VISIBLE_DIGITS = 4
        private val MASKED = Regex("\\*{4}[0-9]{0,$VISIBLE_DIGITS}")

        /**
         * 기관이 보낸 표기를 그대로 믿지 않고 숫자 중 끝 4자리만 남김.
         * 숫자가 4자리보다 적으면 있는 만큼만, 없으면 가림표만 남김.
         */
        fun maskLast4(raw: String): String =
            MASK + raw.filter { it.isDigit() }.takeLast(VISIBLE_DIGITS)
    }
}

/**
 * 한 번의 조회 결과.
 * [isStale]은 이번 조회가 실패해 직전 결과를 대신 돌려줬다는 표시임.
 */
data class AssetSnapshot(
    val assets: List<ExternalAsset>,
    val fetchedAt: Instant,
    val isStale: Boolean = false,
) {
    val totals: AssetTotals
        get() = AssetTotals.of(assets)

    fun markStale() = copy(isStale = true)
}

/**
 * 요약 3칸의 원천.
 * 화면은 금액을 계산하지 않으므로 합계는 여기서 계산함.
 * [assetTotal]은 부채를 제외한 자산 묶음(현금성·투자·기타)의 합이고 부채는 [debt]로 따로 집계함.
 * 잔액이 없거나 통화가 [currency]가 아닌 계좌는 어느 합에도 넣지 않고 [uncountedAccounts]로 건수만 집계함.
 */
data class AssetTotals(
    val currency: Currency,
    val assetTotal: Money,
    val cash: Money,
    val investment: Money,
    val debt: Money,
    val uncountedAccounts: Int,
) {
    companion object {
        fun of(assets: List<ExternalAsset>, currency: Currency = Currency.KRW): AssetTotals {
            val counted = assets.filter { it.balance?.currency == currency }
            fun sumOf(group: AssetGroup): Money =
                counted
                    .filter { it.kind.group == group }
                    .fold(Money.zero(currency)) { acc, asset -> acc.plus(asset.balance!!) }
            val cash = sumOf(AssetGroup.CASH)
            val investment = sumOf(AssetGroup.INVESTMENT)
            return AssetTotals(
                currency,
                cash.plus(investment).plus(sumOf(AssetGroup.OTHER)),
                cash,
                investment,
                sumOf(AssetGroup.DEBT),
                assets.size - counted.size,
            )
        }
    }
}

enum class ConsentStatus {
    NONE,
    ACTIVE,
    EXPIRED,
}

/**
 * 사용자의 금융결제원 동의 상태.
 * 토큰 값은 Keychain에만 있고 여기에는 동의 만료 시각만 있음.
 * 접근 토큰의 만료는 갱신으로 해소되므로 동의 만료와는 다름.
 */
data class AssetConsent(
    val status: ConsentStatus,
    val expiresAt: Instant?,
    val consentedAt: Instant?,
) {
    val isActive: Boolean
        get() = status == ConsentStatus.ACTIVE

    companion object {
        val NONE = AssetConsent(ConsentStatus.NONE, null, null)

        fun of(consentedAt: Instant, expiresAt: Instant, now: Instant): AssetConsent =
            AssetConsent(
                if (now.isBefore(expiresAt)) ConsentStatus.ACTIVE else ConsentStatus.EXPIRED,
                expiresAt,
                consentedAt,
            )
    }
}

/**
 * 동의 흐름 시작.
 * 화면은 [authorizeUrl]을 기본 브라우저에서 열어야 함(앱 안 웹뷰 없음).
 */
data class ConsentStart(val authorizeUrl: String)
