package com.learnrun.app.watch

import android.app.Activity
import android.app.Application
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 앱이 화면에 나온 횟수를 센다(013 FR-018·FR-027의 "앱을 열 때").
 *
 * - 보이는 Activity가 0개에서 1개가 될 때마다 [opens]를 1 올린다. 처음 실행과 백그라운드에서 돌아올 때가 모두 포함된다.
 * - 화면 회전처럼 구성 변경으로 Activity가 다시 만들어지는 것은 앱을 연 것으로 세지 않는다.
 * - 0이면 이 프로세스에서 아직 화면을 연 적이 없다(worker가 프로세스를 띄운 경우). app의 Application이 [install]한다.
 */
class AppOpenTracker : Application.ActivityLifecycleCallbacks {
    private val count = MutableStateFlow(0)
    val opens: StateFlow<Int> = count.asStateFlow()

    // Activity 콜백은 메인 스레드에서만 오므로 잠그지 않는다.
    private var started = 0
    private var changingConfigurations = false

    fun install(application: Application) {
        application.registerActivityLifecycleCallbacks(this)
    }

    internal fun started() {
        if (started++ == 0 && !changingConfigurations) count.value += 1
        changingConfigurations = false
    }

    internal fun stopped(changingConfigurations: Boolean) {
        started--
        this.changingConfigurations = changingConfigurations
    }

    override fun onActivityStarted(activity: Activity) = started()

    override fun onActivityStopped(activity: Activity) = stopped(activity.isChangingConfigurations)

    override fun onActivityCreated(
        activity: Activity,
        savedInstanceState: Bundle?,
    ) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(
        activity: Activity,
        outState: Bundle,
    ) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
