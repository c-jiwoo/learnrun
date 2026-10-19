package com.learnrun.shared.logging

/**
 * 로그 문자열에서 token·생년월일·좌표를 지운다(research 7절, openapi info).
 * 로그 출력 단계에서 거르므로 코드가 실수로 값을 넘겨도 파일·콘솔에 남지 않는다.
 */
object LogRedactor {
    const val MASK = "[REDACTED]"

    private const val SECRET_KEYS =
        "accessToken|refreshToken|idToken|id_token|access_token|refresh_token|confirmationToken|nonce|password|signingKey|signing-key"
    private const val BIRTH_KEYS = "birthDate|birth_date|dateOfBirth"
    private const val COORD_KEYS = "latitude|longitude|lat|lng|lon"

    private val rules: List<Pair<Regex, String>> =
        listOf(
            // JWT(header.payload.signature)
            Regex("""eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]*""") to MASK,
            Regex("""(?i)\b(Bearer)\s+[A-Za-z0-9._~+/=-]+""") to "$1 $MASK",
            Regex("""(?i)(X-Deletion-Confirmation\s*[:=]\s*)\S+""") to "$1$MASK",
            // JSON 문자열 값: "key": "value"
            Regex("""(?i)("(?:$SECRET_KEYS|$BIRTH_KEYS)"\s*:\s*)"(?:[^"\\]|\\.)*"""") to "$1\"$MASK\"",
            // key=value, key: value
            Regex("""(?i)\b((?:$SECRET_KEYS|$BIRTH_KEYS)\s*[=:]\s*)[^\s,;&}\]]+""") to "$1$MASK",
            // 좌표: "latitude": 37.5, latitude=37.5
            Regex("""(?i)("(?:$COORD_KEYS)"\s*:\s*)-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?""") to "$1\"$MASK\"",
            Regex("""(?i)\b((?:$COORD_KEYS)\s*[=:]\s*)-?\d+(?:\.\d+)?""") to "$1$MASK",
            // 이름 없는 좌표 쌍: 37.566535, 126.977969
            Regex("""(?<![\d.])-?\d{1,3}\.\d{4,}\s*,\s*-?\d{1,3}\.\d{4,}(?![\d.])""") to MASK,
        )

    fun redact(text: String?): String {
        if (text.isNullOrEmpty()) return text.orEmpty()
        return rules.fold(text) { acc, (regex, replacement) -> regex.replace(acc, replacement) }
    }
}
