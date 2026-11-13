package com.learnrun.app.resources

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import com.learnrun.core.designsystem.R as DesignR

/**
 * S15P31E104-581: 모듈마다 같은 이름의 string이 있으면 앱에서 하나로 합쳐져 한쪽 값이 덮인다.
 * 종료 사유 문구가 tracking의 "목표 %1$s"로 덮여 결과 화면에 그대로 보였다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class StringResourceCollisionTest {
    @Test
    fun `종료 사유 문구는 designsystem 값 그대로다`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertEquals("목표를 달성해 러닝을 마쳤어요", context.getString(DesignR.string.run_end_goal))
    }

    @Test
    fun `폰 앱에 들어가는 모듈끼리 같은 이름에 다른 값을 가진 string이 없다`() {
        // 단위 테스트의 작업 폴더는 app 모듈이다. wear는 따로 설치되는 앱이라 검사에서 뺀다.
        val root = File("..").canonicalFile
        val files =
            root
                .walkTopDown()
                .onEnter { it.name != "build" && !it.name.startsWith(".") && it.name != "wear" }
                .filter { it.name == "strings.xml" && it.invariantSeparatorsPath.contains("/src/main/res/values/") }
                .toList()
        assertTrue("strings.xml을 찾지 못했어요: $root", files.isNotEmpty())
        val pattern = Regex("""<string name="([^"]+)"[^>]*>([\s\S]*?)</string>""")
        val values = mutableMapOf<String, MutableMap<String, String>>()
        files.forEach { file ->
            val module = file.relativeTo(root).invariantSeparatorsPath.substringBefore("/src/")
            pattern.findAll(file.readText()).forEach { match ->
                values.getOrPut(match.groupValues[1]) { mutableMapOf() }[module] = match.groupValues[2]
            }
        }
        val collisions = values.filter { (_, byModule) -> byModule.size > 1 && byModule.values.toSet().size > 1 }

        assertTrue("모듈 사이 이름이 겹치는 string: $collisions", collisions.isEmpty())
    }
}
