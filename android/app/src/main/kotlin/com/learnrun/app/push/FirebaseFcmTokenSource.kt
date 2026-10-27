package com.learnrun.app.push

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.learnrun.core.data.friends.push.FcmTokenSource
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.tasks.await
import javax.inject.Inject

/**
 * Firebase Cloud Messaging token(T074). `google-services.json`이 없어 FirebaseApp이 초기화되지 않았으면 token이 없다고 보고 아무것도
 * 하지 않는다.
 */
class FirebaseFcmTokenSource
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : FcmTokenSource {
        private val initialized: Boolean
            get() = FirebaseApp.getApps(context).isNotEmpty()

        override suspend fun token(): String? = if (initialized) FirebaseMessaging.getInstance().token.await() else null

        override suspend fun deleteToken() {
            if (initialized) FirebaseMessaging.getInstance().deleteToken().await()
        }
    }
