package com.learnrun.core.data.avatar

import android.content.Context
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.apiCall
import com.learnrun.core.data.network.toDomainError
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.ProfileAvatarRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 본인 프로필 사진(019 FR-019, research R12). 사진 주소는 계정 DB users.avatar_url(Room 29)에 두고, 사진 바이트는
 * `cacheDir/avatars/{userId}-{v}.jpg`와 메모리에 캐시한다. 주소의 `?v=`가 바뀌면 다른 파일이라 이전 사진은 지운다.
 * 이미지 라이브러리 없이 [FoundationApi.getAvatar]로 바이트를 받는다.
 */
@Singleton
class AvatarRepositoryImpl
    @Inject
    constructor(
        private val api: FoundationApi,
        private val databases: UserDatabaseProvider,
        @ApplicationContext private val context: Context,
    ) : ProfileAvatarRepository {
        private val memory = mutableMapOf<String, ByteArray>()

        override suspend fun image(url: String): ByteArray? {
            val userId = databases.currentUserId() ?: return null
            synchronized(memory) { memory[url] }?.let { return it }
            val file = cacheFile(userId, url)
            val cached = withContext(Dispatchers.IO) { file.takeIf { it.exists() }?.readBytes() }
            if (cached != null) return cached.also { remember(url, it) }
            val response =
                try {
                    api.getAvatar(url)
                } catch (_: IOException) {
                    return null
                }
            val bytes =
                withContext(Dispatchers.IO) {
                    try {
                        response.body()?.use { it.bytes() }?.takeIf { response.isSuccessful }
                    } catch (_: IOException) {
                        null
                    }
                } ?: return null
            store(userId, url, bytes)
            return bytes
        }

        override suspend fun upload(jpeg: ByteArray): DomainResult<Unit> {
            val userId = databases.currentUserId() ?: return DomainResult.Failure(DomainError.Unauthenticated)
            val saved =
                when (val result = apiCall { api.putAvatar(jpeg.toRequestBody(JPEG)) }) {
                    is DomainResult.Failure -> return result
                    is DomainResult.Success -> result.value.avatarUrl
                }
            // 방금 올린 사진은 다시 받지 않고 바로 보인다.
            store(userId, saved, jpeg)
            saveUrl(userId, saved)
            return DomainResult.Success(Unit)
        }

        override suspend fun delete(): DomainResult<Unit> {
            val userId = databases.currentUserId() ?: return DomainResult.Failure(DomainError.Unauthenticated)
            val response =
                try {
                    api.deleteAvatar()
                } catch (_: IOException) {
                    return DomainResult.Failure(DomainError.Offline)
                }
            if (!response.isSuccessful) return DomainResult.Failure(response.toDomainError())
            saveUrl(userId, null)
            withContext(Dispatchers.IO) { clearFiles(userId, keep = null) }
            return DomainResult.Success(Unit)
        }

        override suspend fun refresh(): DomainResult<Unit> {
            val userId = databases.currentUserId() ?: return DomainResult.Failure(DomainError.Unauthenticated)
            return when (val result = apiCall { api.getProfile() }) {
                is DomainResult.Failure -> {
                    result
                }

                is DomainResult.Success -> {
                    if (result.value.user.id
                            .toString() == userId.toString()
                    ) {
                        saveUrl(userId, result.value.user.avatarUrl)
                    }
                    DomainResult.Success(Unit)
                }
            }
        }

        private suspend fun saveUrl(
            userId: Id,
            url: String?,
        ) {
            val opened = databases.current.value?.takeIf { it.userId == userId } ?: return
            databases.withOpened(opened) {
                val dao = opened.database.userDao()
                dao.get(userId.toString())?.takeIf { it.avatarUrl != url }?.let { dao.upsert(it.copy(avatarUrl = url)) }
                Unit
            }
        }

        private suspend fun store(
            userId: Id,
            url: String,
            bytes: ByteArray,
        ) {
            remember(url, bytes)
            withContext(Dispatchers.IO) {
                val file = cacheFile(userId, url)
                try {
                    file.parentFile?.mkdirs()
                    file.writeBytes(bytes)
                    clearFiles(userId, keep = file)
                } catch (_: IOException) {
                    // 캐시를 못 써도 사진은 메모리에서 보인다.
                }
            }
        }

        /**
         * 이 기기에 남은 사진 캐시(메모리·`cacheDir/avatars`)를 지운다. 로그아웃 직전과 계정 삭제 확정 뒤 훅([AvatarDataModule])이 부른다.
         * [userId]를 모르면(삭제 확정 때 토큰도 DB도 없음) 모든 계정의 사진 파일을 지운다.
         */
        suspend fun clearCache(userId: Id?) {
            synchronized(memory) { memory.clear() }
            withContext(Dispatchers.IO) {
                directory()
                    .listFiles { file -> userId == null || file.name.startsWith("$userId-") }
                    ?.forEach { it.delete() }
            }
        }

        private fun remember(
            url: String,
            bytes: ByteArray,
        ) = synchronized(memory) {
            // 본인 사진 하나만 쓰므로 바뀌면 이전 것을 버린다.
            memory.clear()
            memory[url] = bytes
        }

        private fun clearFiles(
            userId: Id,
            keep: File?,
        ) {
            directory().listFiles { file -> file.name.startsWith("$userId-") && file != keep }?.forEach { it.delete() }
            if (keep == null) synchronized(memory) { memory.clear() }
        }

        private fun directory(): File = File(context.cacheDir, DIRECTORY)

        // 주소의 ?v= 값을 파일 이름에 쓴다. 파일 이름에 쓸 수 없는 글자는 버린다.
        private fun cacheFile(
            userId: Id,
            url: String,
        ): File {
            val version = url.substringAfter("v=", missingDelimiterValue = url.hashCode().toUInt().toString(16))
            return File(directory(), "$userId-${version.filter { it.isLetterOrDigit() }}.jpg")
        }

        private companion object {
            const val DIRECTORY = "avatars"
            val JPEG = "image/jpeg".toMediaType()
        }
    }
