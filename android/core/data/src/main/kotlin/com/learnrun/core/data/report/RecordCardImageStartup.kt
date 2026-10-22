package com.learnrun.core.data.report

import android.util.Log
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.report.card.CardImageSweeper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * 앱 프로세스 시작 뒤 계정 DB가 처음 열릴 때마다(계정별 한 번) 기록 카드 이미지 파일을 정리한다. [UploadHoldStartup]과 같은 방식이다.
 * run이 지워지면(버리기, 계정 삭제) `record_cards` 행은 CASCADE로 지워지지만 `files/cards/{id}.png`는 남는다. 공유용 복사본
 * `cacheDir/cards/`는 비우고, `record_cards`에 없는 보관 이미지는 지운다.
 * 카드 이미지 디렉터리는 계정과 상관없이 하나라서, 다른 계정 DB 파일이 기기에 있으면 그 계정의 카드를 지우지 않게 보관 이미지는 두고
 * 다음에 계정 DB가 하나만 남았을 때 지운다. app의 Application이 [install]한다.
 */
class RecordCardImageStartup(
    private val databases: UserDatabaseProvider,
    private val sweeper: CardImageSweeper,
    private val accountDatabases: () -> Int,
    private val scope: CoroutineScope,
) {
    private val done = ConcurrentHashMap.newKeySet<Id>()

    fun install() {
        scope.launch {
            databases.current.filterNotNull().collect { opened ->
                if (done.add(opened.userId)) sweep(opened)
            }
        }
    }

    private suspend fun sweep(opened: UserDatabaseProvider.OpenedDatabase) {
        try {
            sweeper.clearShareCopies()
            if (accountDatabases() > 1) return
            val keep =
                opened.database
                    .recordCardDao()
                    .imagePaths()
                    .toSet()
            // 읽는 사이 계정이 바뀌었으면 그 계정의 카드를 지우지 않게 멈춘다. 다음 프로세스 시작 때 다시 본다.
            if (databases.current.value?.userId != opened.userId) return
            sweeper.deleteUnreferenced(keep)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "sweep failed: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        private const val TAG = "RecordCardImageStartup"

        /** 기기에 있는 계정 DB 파일 수. [UserDatabaseProvider.fileName] 모양(`learnrun-{userId}.db`)만 센다. */
        fun countAccountDatabases(names: Array<String>): Int = names.count { it.startsWith(DB_PREFIX) && it.endsWith(DB_SUFFIX) }

        private const val DB_PREFIX = "learnrun-"
        private const val DB_SUFFIX = ".db"
    }
}
