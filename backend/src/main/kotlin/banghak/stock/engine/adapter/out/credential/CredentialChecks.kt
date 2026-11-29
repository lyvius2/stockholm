package banghak.stock.engine.adapter.out.credential

import banghak.stock.core.domain.account.CredentialCheck
import retrofit2.Response

/**
 * HTTP 상태 → 검증 결과.
 * 401·403만 키 거부임.
 * 429와 5xx는 키와 무관한 일시 실패라 `Unreachable`로 두어 나중에 다시 시도하게 함.
 * `Unreachable` 결과는 서킷 브레이커가 실패로 집계함(`UnreachableResultPredicate`).
 */
internal object CredentialChecks {
    const val RATE_LIMITED = "호출 한도를 넘었습니다. 키 문제가 아니니 잠시 뒤 다시 검증하세요"

    fun fromStatus(
        response: Response<*>,
        detail: Map<String, String> = emptyMap(),
    ): CredentialCheck =
        when (response.code()) {
            in 200..299 -> CredentialCheck.Ok(detail)
            401,
            403 -> CredentialCheck.Rejected(rejection(response))
            429 -> rateLimited()
            else -> CredentialCheck.Unreachable("서버가 HTTP ${response.code()}로 응답했습니다")
        }

    /**
     * 거부 사유에 HTTP 상태와 서비스가 돌려준 오류 문구를 붙임.
     * 키가 틀린 것인지 이용 신청이 안 된 것인지는 서비스 문구로만 구분할 수 있기 때문임.
     * 원문 전체가 아니라 알려진 오류 필드 하나만, 길이를 잘라서 사용함.
     */
    private fun rejection(response: Response<*>): String {
        val body = runCatching { response.errorBody()?.string() }.getOrNull().orEmpty()
        val portalMessage =
            PORTAL_MESSAGE.find(body)?.groupValues?.get(1)?.trim()?.take(MAX_PORTAL_MESSAGE)
        val suffix = if (portalMessage.isNullOrEmpty()) "" else ": $portalMessage"
        return "$REJECTED(HTTP ${response.code()}$suffix)"
    }

    const val REJECTED = "키가 틀렸거나 이 서비스를 사용할 권한이 없습니다"
    private const val MAX_PORTAL_MESSAGE = 80
    // odcloud `msg`, KRX `respMsg`, 네이버 구 API `errorMessage`, API HUB `message`
    private val PORTAL_MESSAGE = Regex(""""(?:msg|respMsg|errorMessage|message)"\s*:\s*"([^"]*)"""")

    fun rateLimited(): CredentialCheck = CredentialCheck.Unreachable(RATE_LIMITED)

    /** 예외 메시지에는 URL(키가 든 쿼리)이 섞일 수 있어 종류 이름만 남김. */
    fun unreachable(cause: Throwable): CredentialCheck =
        CredentialCheck.Unreachable("연결하지 못했습니다(${cause::class.simpleName})")
}
