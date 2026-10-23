package com.learnrun.core.data.db

/**
 * 계정 DB를 어느 저장 공간에서 열지, 서버로 보내도 되는지 정한다.
 * 운영은 [DEFAULT]만 쓰고, debug 빌드의 015 시뮬레이터가 실행별 테스트 공간으로 바꾼다.
 * 기록·계정 설정·outbox가 모두 계정 DB 안에 있어 공간을 바꾸면 셋이 같이 나뉜다.
 */
interface StorageSpace {
    /** null이면 운영 공간이다. 값이 있으면 계정 DB 파일 이름에 붙여 운영 DB와 다른 파일을 연다. */
    fun namespace(): String?

    /** true면 동기화도 네트워크 요청도 보내지 않는다. 테스트 데이터가 운영 서버로 새지 않게 한다. */
    fun transmissionBlocked(): Boolean

    companion object {
        val DEFAULT: StorageSpace =
            object : StorageSpace {
                override fun namespace(): String? = null

                override fun transmissionBlocked(): Boolean = false
            }
    }
}
