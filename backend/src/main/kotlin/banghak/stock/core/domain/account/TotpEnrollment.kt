package banghak.stock.core.domain.account

/**
 * TOTP 등록 화면에 필요한 자료.
 * 시드 문자열은 수동 키로 한 번만 보여 주고 QR은 데몬이 이미지로 만듦.
 *
 * @property qrPng otpauth URI를 담은 PNG
 * @property manualKey base32 시드. "수동 키 보기"에서 한 번만 표시함
 */
class TotpEnrollment(val qrPng: ByteArray, val manualKey: String) {
    override fun toString(): String = "TotpEnrollment(****)"
}
