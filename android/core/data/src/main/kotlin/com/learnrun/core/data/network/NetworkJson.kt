package com.learnrun.core.data.network

import kotlinx.serialization.json.Json

/**
 * openapi.yaml wire 형식(camelCase, UTC RFC3339, UUID) 설정.
 *
 * - ignoreUnknownKeys: minor 개정에서 서버가 선택 필드를 더해도 앱이 깨지지 않게 무시한다(research 6절).
 * - explicitNulls·encodeDefaults: openapi가 nullable 필드와 기본 목록을 required로 두므로 null과 []도 빠뜨리지 않고 보낸다.
 *   1.1.0에서 required 없이 더한 non-null 타입 필드(autoPause, accountHint)만 DTO에서 `@EncodeDefault(NEVER)`로 뺀다.
 * - enum은 DTO에서 String으로 받는다. 알 수 없는 값도 원문 그대로 보존·재전송하고, 도메인으로 바꿀 때만
 *   Validation(UNKNOWN_CODE)로 거절해 계산하지 않는다. coerceInputValues로 기본값에 덮어쓰지 않는 것도 같은 이유다.
 */
object NetworkJson {
    const val CONTRACT_VERSION = "1.1.0"
    const val CONTRACT_VERSION_1_0_0 = "1.0.0"

    val json: Json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = true
            encodeDefaults = true
            coerceInputValues = false
        }
}
