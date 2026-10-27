package com.learnrun.feature.friends

import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.runBlocking
import java.time.ZoneId

/** 친구 화면 테스트가 함께 쓰는 profile 저장소와 시계. 기본값은 알리기 꺼짐·받기 켜짐·첫 친구 질문 전이다. */
internal object FriendsTestProfiles {
    val clock = FixedClock(FakeFriendRepository.NOW, ZoneId.of("Asia/Seoul"))

    fun profiles(): InMemoryProfileRepository = InMemoryProfileRepository(FakeFriendRepository.id(1), clock, SeededIdGenerator(1401))

    /** 첫 친구 질문을 이미 한 profile. 질문 dialog가 다른 흐름을 가리지 않게 한다. */
    fun alreadyPrompted(): InMemoryProfileRepository =
        profiles().also { runBlocking { it.patch(ProfilePatch(friendSharePromptedAt = Patch.Set(clock.now()))) } }
}
