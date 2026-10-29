package com.learnrun.app.simulator

import com.learnrun.core.domain.tracking.RunSample

/**
 * 실행 하나의 비교·판정용 결과. JVM harness와 앱 판정(ExecutionJudge)이 같은 모델과 [toJson]을 쓴다.
 * 시각은 모두 실행 시작 기준 가상 경과 ms다.
 */
data class SimulationResult(
    val inputDigest: String,
    val fatigue: List<FatigueEvent>,
    val samples: List<RunSample>,
    val events: List<ResultEvent>,
    val coaching: List<CoachingDecision>,
    val voiceLogs: List<SpokenLog>,
    /** 001 TrackingDto JSON. 종료 확정이 없으면 null이다. */
    val finished: String?,
)

/** 엔진 이벤트 한 건. [type]은 RunEvent 클래스 이름, [detail]은 전체 내용이다. 앱은 실행 로그의 run.event에서 같은 값을 읽는다. */
data class ResultEvent(
    val atMs: Long,
    val type: String,
    val detail: String,
)

data class CoachingDecision(
    val atMs: Long,
    val phraseKey: String,
    val source: String,
    val args: Map<String, String>,
)

data class SpokenLog(
    val atMs: Long,
    val phraseKey: String,
    val text: String,
)

/** 008이 연 신호와 닫은 신호. 열고 닫을 때마다 한 줄이다. */
data class FatigueEvent(
    val atMs: Long,
    val kind: String,
    val causes: List<String>,
    val closed: Boolean,
)
