package com.learnrun.app.records

import android.app.Application
import androidx.core.app.CoreComponentFactory
import com.learnrun.app.BuildConfig

/** 기록 관찰용 프로세스에서는 인증·동기화 구독 없이 화면만 연다. */
class RecordsDebugComponentFactory : CoreComponentFactory() {
    override fun instantiateApplication(
        cl: ClassLoader,
        className: String,
    ): Application =
        if (Application.getProcessName() == "${BuildConfig.APPLICATION_ID}:records_debug") {
            RecordsDebugApplication()
        } else {
            super.instantiateApplication(cl, className)
        }
}

class RecordsDebugApplication : Application()
