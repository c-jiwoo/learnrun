package com.learnrun.core.data.avatar

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.entity.UserEntity
import com.learnrun.core.data.network.FakeFoundationApi
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.AuthProvider
import com.learnrun.core.domain.model.UserStatus
import com.learnrun.core.domain.port.ProfileAvatarRepository
import kotlinx.coroutines.test.runTest
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant

/** 019 FR-019: 사진을 올리면 계정 users 행의 사진 주소가 바뀌고, 실패하면 이전 사진을 그대로 둔다. fake flavor 서버를 쓴다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AvatarRepositoryImplTest {
    private lateinit var account: TestAccount
    private lateinit var api: FakeFoundationApi
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3)

    @Before
    fun setUp() =
        runTest {
            account = TestAccount.open()
            api = FakeFoundationApi(userId = java.util.UUID.fromString(account.userId.toString()))
            account.db.userDao().upsert(
                UserEntity(account.userId.toString(), AuthProvider.GOOGLE, "러너", Instant.EPOCH, null, UserStatus.ACTIVE, null, null),
            )
        }

    @After
    fun tearDown() = account.close()

    private fun repository() = AvatarRepositoryImpl(api, account.databases, context)

    private suspend fun storedUrl(): String? =
        account.db
            .userDao()
            .get(account.userId.toString())
            ?.avatarUrl

    @Test
    fun `올리면 사진 주소가 바뀌고 다시 받지 않아도 보인다`() =
        runTest {
            val avatars = repository()

            assertEquals(DomainResult.Success(Unit), avatars.upload(jpeg))

            val url = requireNotNull(storedUrl())
            api.failNext(FakeFoundationApi.Endpoint.GET_AVATAR, FakeFoundationApi.Failure.Timeout)
            assertArrayEquals(jpeg, avatars.image(url))
            // 새로 만든 저장소(앱 재시작)도 기기 캐시에서 읽는다.
            api.failNext(FakeFoundationApi.Endpoint.GET_AVATAR, FakeFoundationApi.Failure.Timeout)
            assertArrayEquals(jpeg, repository().image(url))
        }

    @Test
    fun `로그아웃·삭제 훅이 캐시를 비우면 기기에 남은 사진이 없다`() =
        runTest {
            val avatars = repository()
            avatars.upload(jpeg)
            val url = requireNotNull(storedUrl())
            val directory = File(context.cacheDir, "avatars")
            assertTrue(directory.listFiles().orEmpty().any { it.name.startsWith("${account.userId}-") })

            avatars.clearCache(account.userId)

            assertTrue(directory.listFiles().orEmpty().none { it.name.startsWith("${account.userId}-") })
            // 메모리에도 없어서 서버에서 받지 못하면 사진이 없다.
            api.failNext(FakeFoundationApi.Endpoint.GET_AVATAR, FakeFoundationApi.Failure.Timeout)
            assertNull(avatars.image(url))

            // 계정을 모르는 삭제 확정도 남은 파일을 모두 지운다.
            avatars.upload(jpeg + jpeg)
            avatars.clearCache(null)
            assertTrue(directory.listFiles().orEmpty().isEmpty())
        }

    @Test
    fun `너무 크거나 연결이 없으면 실패를 알리고 이전 사진을 둔다`() =
        runTest {
            val avatars = repository()
            avatars.upload(jpeg)
            val before = storedUrl()

            api.failNext(FakeFoundationApi.Endpoint.PUT_AVATAR, FakeFoundationApi.Failure.Http(413, ProfileAvatarRepository.TOO_LARGE))
            assertEquals(
                DomainResult.Failure(DomainError.Validation(ProfileAvatarRepository.TOO_LARGE)),
                avatars.upload(jpeg + jpeg),
            )
            api.failNext(FakeFoundationApi.Endpoint.PUT_AVATAR, FakeFoundationApi.Failure.Timeout)
            assertEquals(DomainResult.Failure(DomainError.Offline), avatars.upload(jpeg + jpeg))

            assertEquals(before, storedUrl())
        }

    @Test
    fun `지우면 주소가 비고 다른 기기에서 바꾼 사진은 refresh로 받는다`() =
        runTest {
            val avatars = repository()
            avatars.upload(jpeg)

            assertEquals(DomainResult.Success(Unit), avatars.delete())
            assertNull(storedUrl())

            // 다른 기기가 올린 사진.
            api.putAvatar(jpeg.toRequestBody())
            assertEquals(DomainResult.Success(Unit), avatars.refresh())
            assertArrayEquals(jpeg, avatars.image(requireNotNull(storedUrl())))
        }
}
