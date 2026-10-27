package com.learnrun.core.simulator.course

/** 기본 코스 3종(resources/courses). 시나리오와 같은 코스 규칙으로 읽는다. GPS 오차·끊김·바람 구간은 없다. */
object CourseResources {
    val NAMES = listOf("track-400m", "flat-5k", "hill")

    fun text(name: String): String =
        requireNotNull(javaClass.getResourceAsStream("/courses/$name.json")) { "기본 코스 $name 이 없다" }
            .use { it.readBytes().toString(Charsets.UTF_8) }

    fun load(name: String): CourseValidation = CourseValidator.validate(text(name))
}
