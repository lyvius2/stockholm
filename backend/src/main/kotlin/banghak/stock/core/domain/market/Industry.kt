package banghak.stock.core.domain.market

import banghak.stock.core.domain.money.Currency
import banghak.stock.core.domain.money.Money
import banghak.stock.core.domain.money.Percent
import banghak.stock.core.domain.money.RoundingRules
import java.math.BigDecimal
import java.time.LocalDate

/**
 * 산업군.
 * 국내 종목은 한국표준산업분류의 중분류(코드 앞 두 자리)임.
 */
data class Industry(val code: String, val name: String)

/** 어느 날 한 종목의 종가와 시가총액, 그리고 그 회사의 산업 분류 코드. */
data class IndustryQuote(
    val symbol: Symbol,
    val industryCode: String,
    val close: BigDecimal,
    val marketCap: BigDecimal,
)

/**
 * 같은 산업군의 종목 하나.
 *
 * @param dayChange 직전 거래일 종가 대비 등락률. 직전 거래일 값이 없으면 null
 */
data class IndustryPeer(
    val symbol: Symbol,
    val name: String,
    val marketCap: Money,
    val close: Money,
    val dayChange: Percent?,
)

/**
 * 산업군 안에서 한 종목의 자리.
 * 수익률은 시가총액의 변화율이며 두 날 모두 값이 있는 종목만으로 계산함.
 *
 * @param rank 산업군 안의 시가총액 순위(1부터)
 * @param stockReturn 종목의 최근 20거래일 수익률. 20거래일 전 값이 없으면 null
 * @param industryReturn 산업군 전체의 최근 20거래일 수익률. 20거래일 전 값이 없으면 null
 */
data class IndustryStanding(
    val industry: Industry,
    val asOf: LocalDate,
    val rank: Int,
    val memberCount: Int,
    val stockReturn: Percent?,
    val industryReturn: Percent?,
) {
    /** 종목 수익률 − 산업군 수익률. */
    val excessReturn: Percent?
        get() {
            val stock = stockReturn ?: return null
            val industry = industryReturn ?: return null
            return Percent(stock.ratio - industry.ratio)
        }
}

/** 화면에 보일 종목의 산업군 자리와 같은 산업군의 시가총액 상위 종목. */
data class StockIndustry(
    val symbol: Symbol,
    val standing: IndustryStanding,
    val peers: List<IndustryPeer>,
)

/**
 * 한 산업군의 종목들을 세 날(기준일·직전 거래일·20거래일 전)의 값으로 놓고 순위와 수익률을 계산함.
 * 금액은 원화이며 정보 표시용임.
 *
 * @param today 기준일의 종목들
 * @param previousDay 직전 거래일의 종목들(등락률의 기준)
 * @param baseline 20거래일 전의 종목들(수익률의 기준). 자료가 모자라면 빈 목록
 */
class IndustryBoard(
    private val industry: Industry,
    private val asOf: LocalDate,
    today: List<IndustryQuote>,
    previousDay: List<IndustryQuote>,
    baseline: List<IndustryQuote>,
) {
    private val ranked = today.sortedByDescending { it.marketCap }
    private val previousCloses = previousDay.associate { it.symbol to it.close }
    private val baselineCaps = baseline.associate { it.symbol to it.marketCap }

    /**
     * [symbol]의 자리와 같은 산업군 종목을 돌려줌.
     * 기준일에 그 종목의 값이 없으면 null.
     *
     * @param nameOf 종목 이름을 찾는 함수
     */
    fun viewOf(symbol: Symbol, nameOf: (Symbol) -> String): StockIndustry? {
        val index = ranked.indexOfFirst { it.symbol == symbol }
        if (index < 0) return null
        val own = ranked[index]
        val standing =
            IndustryStanding(
                industry = industry,
                asOf = asOf,
                rank = index + 1,
                memberCount = ranked.size,
                stockReturn = returnOf(listOf(own)),
                industryReturn = returnOf(ranked),
            )
        return StockIndustry(symbol, standing, peersOf(own).map { peerOf(it, nameOf) })
    }

    // 더 가까운 분류(소분류, 코드 앞 세 자리가 같음)의 종목을 먼저, 그 안에서는 시가총액이 큰 순서로 고름
    private fun peersOf(own: IndustryQuote): List<IndustryQuote> =
        ranked
            .filter { it.symbol != own.symbol }
            .sortedWith(
                compareByDescending<IndustryQuote> { isSameSubclass(it, own) }
                    .thenByDescending { it.marketCap }
            )
            .take(PEER_COUNT)

    private fun isSameSubclass(other: IndustryQuote, own: IndustryQuote): Boolean =
        own.industryCode.length >= SUBCLASS_DIGITS &&
            other.industryCode.take(SUBCLASS_DIGITS) == own.industryCode.take(SUBCLASS_DIGITS)

    // 두 날 모두 값이 있는 종목의 시가총액 합으로 계산해, 그 사이 새로 상장한 종목이 수익률을 부풀리지 않게 함
    private fun returnOf(members: List<IndustryQuote>): Percent? {
        val both = members.filter { baselineCaps[it.symbol]?.signum() == 1 }
        if (both.isEmpty()) return null
        val now = both.sumOf { it.marketCap }
        val before = both.sumOf { baselineCaps.getValue(it.symbol) }
        return changeOf(now, before)
    }

    private fun peerOf(quote: IndustryQuote, nameOf: (Symbol) -> String) =
        IndustryPeer(
            symbol = quote.symbol,
            name = nameOf(quote.symbol),
            marketCap = Money(quote.marketCap, Currency.KRW),
            close = Money(quote.close, Currency.KRW),
            dayChange =
                previousCloses[quote.symbol]
                    ?.takeIf { it.signum() == 1 }
                    ?.let { changeOf(quote.close, it) },
        )

    private fun changeOf(now: BigDecimal, before: BigDecimal): Percent =
        Percent((now - before).divide(before, RoundingRules.RATIO_SCALE, RoundingRules.MONEY))

    companion object {
        const val PEER_COUNT = 10
        private const val SUBCLASS_DIGITS = 3
    }
}

/**
 * 한국표준산업분류(10차 개정) 중분류의 이름.
 * DART 기업개황의 업종 코드(2~5자리)는 앞 두 자리가 중분류임.
 */
object KsicDivisions {
    /**
     * 업종 코드가 속한 중분류.
     * 코드가 두 자리보다 짧거나 표에 없으면 null.
     */
    fun of(industryCode: String): Industry? {
        val code = industryCode.trim().take(DIVISION_DIGITS)
        return NAMES[code]?.let { Industry(code, it) }
    }

    const val DIVISION_DIGITS = 2

    private val NAMES: Map<String, String> =
        mapOf(
            "01" to "농업",
            "02" to "임업",
            "03" to "어업",
            "05" to "석탄·원유·천연가스 광업",
            "06" to "금속 광업",
            "07" to "비금속광물 광업",
            "08" to "광업 지원 서비스업",
            "10" to "식료품 제조업",
            "11" to "음료 제조업",
            "12" to "담배 제조업",
            "13" to "섬유제품 제조업",
            "14" to "의복·액세서리·모피제품 제조업",
            "15" to "가죽·가방·신발 제조업",
            "16" to "목재·나무제품 제조업",
            "17" to "펄프·종이·종이제품 제조업",
            "18" to "인쇄·기록매체 복제업",
            "19" to "코크스·연탄·석유정제품 제조업",
            "20" to "화학 물질·화학제품 제조업",
            "21" to "의료용 물질·의약품 제조업",
            "22" to "고무·플라스틱제품 제조업",
            "23" to "비금속 광물제품 제조업",
            "24" to "1차 금속 제조업",
            "25" to "금속 가공제품 제조업",
            "26" to "전자 부품·컴퓨터·영상·음향·통신장비 제조업",
            "27" to "의료·정밀·광학 기기·시계 제조업",
            "28" to "전기장비 제조업",
            "29" to "기타 기계·장비 제조업",
            "30" to "자동차·트레일러 제조업",
            "31" to "기타 운송장비 제조업",
            "32" to "가구 제조업",
            "33" to "기타 제품 제조업",
            "34" to "산업용 기계·장비 수리업",
            "35" to "전기·가스·증기·공기 조절 공급업",
            "36" to "수도업",
            "37" to "하수·폐수·분뇨 처리업",
            "38" to "폐기물 수집·운반·처리·원료 재생업",
            "39" to "환경 정화·복원업",
            "41" to "종합 건설업",
            "42" to "전문직별 공사업",
            "45" to "자동차·부품 판매업",
            "46" to "도매·상품 중개업",
            "47" to "소매업",
            "49" to "육상 운송·파이프라인 운송업",
            "50" to "수상 운송업",
            "51" to "항공 운송업",
            "52" to "창고·운송관련 서비스업",
            "55" to "숙박업",
            "56" to "음식점·주점업",
            "58" to "출판업",
            "59" to "영상·오디오 기록물 제작·배급업",
            "60" to "방송업",
            "61" to "우편·통신업",
            "62" to "컴퓨터 프로그래밍·시스템 통합·관리업",
            "63" to "정보서비스업",
            "64" to "금융업",
            "65" to "보험·연금업",
            "66" to "금융·보험관련 서비스업",
            "68" to "부동산업",
            "70" to "연구개발업",
            "71" to "전문 서비스업",
            "72" to "건축 기술·엔지니어링·기타 과학기술 서비스업",
            "73" to "기타 전문·과학·기술 서비스업",
            "74" to "사업시설 관리·조경 서비스업",
            "75" to "사업 지원 서비스업",
            "76" to "임대업",
            "84" to "공공 행정·국방·사회보장 행정",
            "85" to "교육 서비스업",
            "86" to "보건업",
            "87" to "사회복지 서비스업",
            "90" to "창작·예술·여가관련 서비스업",
            "91" to "스포츠·오락관련 서비스업",
            "94" to "협회·단체",
            "95" to "개인·소비용품 수리업",
            "96" to "기타 개인 서비스업",
        )
}

/** 국내 종목코드의 규칙. */
object KrShareCodes {
    /**
     * 우선주가 딸린 보통주의 종목.
     * 우선주의 종목코드는 보통주 코드의 끝자리만 다르고, 공시와 기업 정보는 보통주의 법인으로 찾음.
     */
    fun commonShareOf(preferred: Symbol): Symbol =
        Symbol(Market.KR, preferred.code.dropLast(1) + COMMON_SUFFIX)

    private const val COMMON_SUFFIX = "0"
}
