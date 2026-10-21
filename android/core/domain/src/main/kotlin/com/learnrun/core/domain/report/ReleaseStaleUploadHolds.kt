package com.learnrun.core.domain.report

import com.learnrun.core.domain.common.DomainResult

/**
 * 앱 프로세스 시작 때 남은 hold를 모두 푼다(research 15절 "앱 종료"). 시작 시점에는 결과 화면이 열려 있을 수 없으므로
 * 남은 hold는 모두 응답 없이 끝난 것이다. 계정 DB를 연 직후 한 번 부르고, 푼 것이 있으면 저장소가 sync를 깨운다.
 */
class ReleaseStaleUploadHolds(
    private val holds: UploadHoldRepository,
) {
    suspend operator fun invoke(): DomainResult<Int> = holds.releaseAll()
}
