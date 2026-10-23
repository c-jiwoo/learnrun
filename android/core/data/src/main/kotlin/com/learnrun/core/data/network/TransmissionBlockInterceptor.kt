package com.learnrun.core.data.network

import com.learnrun.core.data.db.StorageSpace
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/** [StorageSpace]가 전송을 막는 동안 모든 요청을 보내지 않고 오프라인처럼 실패시킨다(015 시뮬레이터 테스트 공간). */
class TransmissionBlockInterceptor(
    private val space: StorageSpace,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        if (space.transmissionBlocked()) throw IOException("transmission blocked in simulator storage space")
        return chain.proceed(chain.request())
    }
}
