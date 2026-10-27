package com.learnrun.core.simulator.scenario

/** 버전 관리하는 기본 시나리오(resources/scenarios). 앱과 JVM이 같은 파일을 같은 parser로 읽는다. */
object ScenarioResources {
    val NAMES = listOf("normal-run", "pace-excursion", "interval-run", "late-fatigue", "gps-outage", "watch-reconnect")

    /** 아직 리소스가 없는 시나리오는 빼고 돌려준다. */
    fun available(): List<String> = NAMES.filter { exists(it) }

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
