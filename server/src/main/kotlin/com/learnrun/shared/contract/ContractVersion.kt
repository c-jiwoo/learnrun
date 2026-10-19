package com.learnrun.shared.contract

/** 공통 계약 버전. 서버는 1.0.0·1.1.0 payload를 모두 받는다(research 11절). */
object ContractVersion {
    const val V1_0_0 = "1.0.0"
    const val V1_1_0 = "1.1.0"
    const val CURRENT = V1_1_0

    val SUPPORTED: Set<String> = setOf(V1_0_0, V1_1_0)

    fun isSupported(version: String): Boolean = version in SUPPORTED
}
