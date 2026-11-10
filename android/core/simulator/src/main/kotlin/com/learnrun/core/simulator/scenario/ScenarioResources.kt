package com.learnrun.core.simulator.scenario

/** 버전 관리하는 기본 시나리오(resources/scenarios). 앱과 JVM이 같은 파일을 같은 parser로 읽는다. */
object ScenarioResources {
    val NAMES = listOf("normal-run", "pace-excursion", "late-fatigue", "gps-outage", "watch-reconnect")

    /** 기본 6종 집계(SC-001·SC-010)에 넣지 않는 시나리오. first-assessment는 반영 모드로 첫 측정 흐름을 보는 용도다(T106). */
    val EXTRA = listOf("first-assessment")

    /**
     * 결과 화면의 경우마다 하나씩 보는 결과별 시나리오(FR-039). 초기 상태는 10분 목표이고, `outcome` 비율을 적어 두어
     * 반영 모드 "지금 계정 상태"로 시작하면 계정의 이번 러닝 목표·목표 페이스 범위에 맞춰 길이와 페이스를 다시 정한다.
     * 기본 6종 집계에는 넣지 않는다.
     */
    val OUTCOMES =
        listOf(
            "result-pass",
            "result-fail",
            "result-pass-swing",
            "result-overpace",
            "result-too-slow",
            "result-late-fatigue",
            "result-challenge-pass",
            "result-challenge-fail",
            "result-level-up",
            "result-short",
        )

    /** 앱 목록에 보일 시나리오. 아직 리소스가 없는 시나리오는 빼고 돌려준다. */
    fun available(): List<String> = (NAMES + EXTRA + OUTCOMES).filter { exists(it) }

    fun exists(name: String): Boolean = javaClass.getResource(path(name)) != null

    fun text(name: String): String =
        requireNotNull(javaClass.getResourceAsStream(path(name))) { "기본 시나리오 $name 이 없다" }
            .use { it.readBytes().toString(Charsets.UTF_8) }

    fun load(
        name: String,
        expectedBaseline: ExpectedBaseline? = null,
    ): ScenarioParseResult = ScenarioParser.parse(text(name), expectedBaseline)

    private fun path(name: String) = "/scenarios/$name.json"
}
