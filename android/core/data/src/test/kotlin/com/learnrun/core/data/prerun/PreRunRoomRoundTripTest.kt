package com.learnrun.core.data.prerun

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.prerun.room.WeatherCacheEntity
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.model.run.WeatherHour
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration

/** 005 전용 Room 변환기가 날씨 시각·수치를 손실 없이 왕복하는지 검증한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PreRunRoomRoundTripTest {
    private lateinit var account: TestAccount

    @Before
    fun setUp() {
        account = TestAccount.open()
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `날씨 캐시는 시각과 풍속 풍향을 Room 저장 후 그대로 복원한다`() =
        runTest {
            val cache =
                WeatherCacheEntity(
                    userId = account.userId.toString(),
                    fetchedAt = RunFixtures.START,
                    queryLatitude = 37.51,
                    queryLongitude = 127.03,
                    issuedAt = RunFixtures.START.minus(Duration.ofMinutes(30)),
                    hours =
                        listOf(
                            WeatherHour(RunFixtures.START, 2.5, 90.0),
                            WeatherHour(RunFixtures.START.plus(Duration.ofHours(1)), 5.2, 225.5),
                        ),
                )

            account.db.weatherCacheDao().upsert(cache)

            assertEquals(cache, account.db.weatherCacheDao().get(account.userId.toString()))
        }
}
