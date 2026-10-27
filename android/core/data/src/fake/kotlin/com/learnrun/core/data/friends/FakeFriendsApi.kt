package com.learnrun.core.data.friends

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.ErrorBodyDto
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.friends.FriendCodeFormat
import com.learnrun.core.domain.friends.FriendErrorCodes
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** fake 세계의 계정. 친구 화면은 [FakeFriendsApi.currentAccount] 시점에서 본다. */
data class FakeFriendAccount(
    val id: UUID,
    val nickname: String,
    val code: String,
)

/**
 * 서버 없이 014 앱 endpoint 계약대로 답하는 fake(fake flavor 전용, 운영 빌드에 들어가지 않는다, 014 tasks T013).
 * 메모리 안의 계정 [A]·[B]·[C] 사이에서 요청·수락·거절·삭제·차단을 서버와 같은 규칙과 오류 code로 처리한다(research R7·R8, data-model 3~5절).
 * - 거절·받은 요청에서 차단한 요청은 보낸 사람에게 만료 전까지 outgoing으로 남는다.
 * - 맞요청은 수락으로 처리한다. 상한은 친구 관계만 센다.
 * - 남용 방지(429)와 push는 흉내 내지 않는다.
 * debug 메뉴나 테스트가 [currentAccount]를 바꿔 두 계정 흐름을 확인한다.
 */
class FakeFriendsApi(
    private val clock: Clock = SystemClock,
    private val friendLimit: Int = 50,
    private val requestExpiry: Duration = Duration.ofDays(30),
) : FriendsApi {
    private val lock = Any()
    private val accounts = linkedMapOf(A.id to A, B.id to B, C.id to C)
    private val codes = accounts.values.associate { it.id to it.code }.toMutableMap()
    private val revokedCodes = mutableSetOf<String>()
    private val issuedAt = mutableMapOf<UUID, Instant>()
    private val requests = mutableListOf<FakeRequest>()
    private val friendships = mutableMapOf<Set<UUID>, Instant>()
    private val blocks = mutableMapOf<Pair<UUID, UUID>, Instant>()
    private var reissueCount = 0

    /** 등록된 FCM token. key는 (계정, deviceId)다. fake flavor에서는 실제로 보내지 않는다. */
    val pushDevices = mutableMapOf<Pair<UUID, UUID>, String>()

    /** 지금 로그인한 것으로 보는 계정. */
    @Volatile
    var currentAccount: FakeFriendAccount = A

    override suspend fun getFriendsHome(): Response<FriendsHomeDto> =
        synchronized(lock) {
            val me = currentAccount.id
            val now = clock.now()
            Response.success(
                FriendsHomeDto(
                    code = codeOf(me),
                    friends =
                        friendships
                            .filterKeys { me in it }
                            .map { (pair, since) -> FriendDto(pair.first { it != me }, nicknameOf(pair.first { it != me }), since) }
                            .sortedBy { it.nickname },
                    incoming =
                        requests
                            .filter { it.addressee == me && it.status == Status.PENDING && it.expiresAt > now }
                            .sortedBy { it.createdAt }
                            .map { it.item(peer = it.requester) },
                    outgoing =
                        requests
                            .filter { it.requester == me && it.status in LIVE && it.expiresAt > now }
                            .sortedByDescending { it.createdAt }
                            .map { it.item(peer = it.addressee) },
                    friendLimit = friendLimit,
                    serverTime = now,
                ),
            )
        }

    override suspend fun reissueFriendCode(): Response<FriendCodeDto> =
        synchronized(lock) {
            val me = currentAccount.id
            codes[me]?.let { revokedCodes += it }
            reissueCount += 1
            codes[me] = nextCode()
            issuedAt[me] = clock.now()
            Response.success(codeOf(me))
        }

    override suspend fun sendFriendRequest(body: FriendRequestCreateDto): Response<FriendRequestResultDto> =
        synchronized(lock) {
            val me = currentAccount.id
            val now = clock.now()
            val code = FriendCodeFormat.normalize(body.code) ?: return error(400, FriendErrorCodes.VALIDATION_FAILED)
            val peer =
                codes.entries.firstOrNull { it.value == code && code !in revokedCodes }?.key
                    ?: return error(404, FriendErrorCodes.FRIEND_CODE_NOT_FOUND)
            if (peer == me) return error(422, FriendErrorCodes.OWN_FRIEND_CODE)
            if ((me to peer) in blocks) return error(422, FriendErrorCodes.PEER_BLOCKED_BY_ME)
            if (setOf(me, peer) in friendships) return error(409, FriendErrorCodes.ALREADY_FRIENDS)
            expireStale(now)
            if (requests.any { it.requester == me && it.addressee == peer && it.status in LIVE }) {
                return error(409, FriendErrorCodes.FRIEND_REQUEST_ALREADY_SENT)
            }
            if ((peer to me) in blocks) return error(403, FriendErrorCodes.FRIEND_REQUEST_NOT_ALLOWED)
            val reverse = requests.firstOrNull { it.requester == peer && it.addressee == me && it.status == Status.PENDING }
            if (reverse != null) {
                if (countFriends(me) >= friendLimit) return error(409, FriendErrorCodes.FRIEND_LIMIT_REACHED)
                if (countFriends(peer) >= friendLimit) return error(409, FriendErrorCodes.PEER_FRIEND_LIMIT_REACHED)
                reverse.status = Status.ACCEPTED
                friendships[setOf(me, peer)] = now
                return Response.success(201, FriendRequestResultDto("BECAME_FRIENDS", friend = FriendDto(peer, nicknameOf(peer), now)))
            }
            if (countFriends(me) >= friendLimit) return error(409, FriendErrorCodes.FRIEND_LIMIT_REACHED)
            val request = FakeRequest(UUID.randomUUID(), me, peer, now, now.plus(requestExpiry))
            requests += request
            Response.success(201, FriendRequestResultDto("REQUESTED", request = request.item(peer = peer)))
        }

    override suspend fun acceptFriendRequest(requestId: UUID): Response<FriendDto> =
        synchronized(lock) {
            val me = currentAccount.id
            val now = clock.now()
            val request =
                requests.firstOrNull { it.id == requestId && it.addressee == me }
                    ?: return error(404, FriendErrorCodes.FRIEND_REQUEST_NOT_FOUND)
            val peer = request.requester
            if (request.status == Status.ACCEPTED && setOf(me, peer) in friendships) {
                return Response.success(FriendDto(peer, nicknameOf(peer), friendships.getValue(setOf(me, peer))))
            }
            if (request.status != Status.PENDING || request.expiresAt <= now) return error(404, FriendErrorCodes.FRIEND_REQUEST_NOT_FOUND)
            if (countFriends(me) >= friendLimit) return error(409, FriendErrorCodes.FRIEND_LIMIT_REACHED)
            if (countFriends(peer) >= friendLimit) return error(409, FriendErrorCodes.PEER_FRIEND_LIMIT_REACHED)
            request.status = Status.ACCEPTED
            friendships[setOf(me, peer)] = now
            Response.success(FriendDto(peer, nicknameOf(peer), now))
        }

    override suspend fun rejectFriendRequest(requestId: UUID): Response<Unit> =
        synchronized(lock) {
            val me = currentAccount.id
            val request =
                requests.firstOrNull { it.id == requestId && it.addressee == me }
                    ?: return error(404, FriendErrorCodes.FRIEND_REQUEST_NOT_FOUND)
            if (request.status == Status.PENDING) request.status = Status.REJECTED
            noContent()
        }

    override suspend fun removeFriend(peerId: UUID): Response<Unit> =
        synchronized(lock) {
            friendships.remove(setOf(currentAccount.id, peerId))
            noContent()
        }

    override suspend fun listBlocks(): Response<BlockListDto> =
        synchronized(lock) {
            val me = currentAccount.id
            Response.success(
                BlockListDto(
                    blocks
                        .filterKeys { it.first == me }
                        .entries
                        .sortedByDescending { it.value }
                        .map { (pair, at) -> BlockedPeerDto(pair.second, nicknameOf(pair.second), at) },
                ),
            )
        }

    override suspend fun blockPeer(body: BlockCreateDto): Response<Unit> =
        synchronized(lock) {
            val me = currentAccount.id
            val peer = body.peerId
            if (peer == me) return error(400, FriendErrorCodes.VALIDATION_FAILED)
            if ((me to peer) in blocks) return noContent()
            val related =
                setOf(me, peer) in friendships ||
                    requests.any { it.requester == peer && it.addressee == me && it.status == Status.PENDING }
            if (!related) return error(404, FriendErrorCodes.NOT_FOUND)
            friendships.remove(setOf(me, peer))
            requests.filter { it.status == Status.PENDING }.forEach {
                when {
                    it.requester == me && it.addressee == peer -> it.status = Status.CANCELLED
                    it.requester == peer && it.addressee == me -> it.status = Status.REJECTED
                }
            }
            blocks[me to peer] = clock.now()
            noContent()
        }

    override suspend fun unblockPeer(peerId: UUID): Response<Unit> =
        synchronized(lock) {
            blocks.remove(currentAccount.id to peerId)
            noContent()
        }

    override suspend fun putPushDevice(
        deviceId: UUID,
        body: PushDevicePutDto,
    ): Response<Unit> =
        synchronized(lock) {
            // 같은 token이 다른 계정·기기에 있으면 지운다(서버 규칙).
            pushDevices.entries.removeAll { it.value == body.fcmToken && it.key != (currentAccount.id to deviceId) }
            pushDevices[currentAccount.id to deviceId] = body.fcmToken
            noContent()
        }

    override suspend fun deletePushDevice(deviceId: UUID): Response<Unit> =
        synchronized(lock) {
            pushDevices.remove(currentAccount.id to deviceId)
            noContent()
        }

    private fun expireStale(now: Instant) {
        requests.filter { it.status in LIVE && it.expiresAt <= now }.forEach { it.status = Status.EXPIRED }
    }

    private fun countFriends(user: UUID): Int = friendships.keys.count { user in it }

    private fun nicknameOf(user: UUID): String = accounts.getValue(user).nickname

    private fun codeOf(user: UUID): FriendCodeDto {
        val code = codes.getValue(user)
        return FriendCodeDto(code, SHARE_BASE_URL + code, issuedAt[user] ?: Instant.EPOCH)
    }

    /** 재발급 순서로 정해지는 코드. 무효가 됐거나 다른 계정이 쓰는 코드는 건너뛴다. */
    private fun nextCode(): String {
        val random = java.util.Random(REISSUE_SEED + reissueCount)
        while (true) {
            val code =
                String(CharArray(FriendCodeFormat.LENGTH) { FriendCodeFormat.ALPHABET[random.nextInt(FriendCodeFormat.ALPHABET.length)] })
            if (code !in revokedCodes && code !in codes.values) return code
        }
    }

    private fun FakeRequest.item(peer: UUID) = FriendRequestItemDto(id, peer, nicknameOf(peer), createdAt, expiresAt)

    private fun noContent(): Response<Unit> = Response.success(204, Unit)

    private fun <T> error(
        code: Int,
        errorCode: String,
    ): Response<T> {
        val dto = ErrorDto(ErrorBodyDto(errorCode, errorCode.lowercase().replace('_', ' '), "fake-${UUID.randomUUID()}"))
        val raw =
            okhttp3.Response
                .Builder()
                .code(code)
                .message(errorCode)
                .protocol(Protocol.HTTP_1_1)
                .request(Request.Builder().url("http://fake.learnrun/api/v1/").build())
                .build()
        return Response.error(NetworkJson.json.encodeToString(ErrorDto.serializer(), dto).toResponseBody(JSON), raw)
    }

    private enum class Status { PENDING, ACCEPTED, REJECTED, EXPIRED, CANCELLED }

    private class FakeRequest(
        val id: UUID,
        val requester: UUID,
        val addressee: UUID,
        val createdAt: Instant,
        val expiresAt: Instant,
        var status: Status = Status.PENDING,
    )

    companion object {
        const val SHARE_BASE_URL = "https://k15e104.p.ssafy.io/f/"
        private val JSON = "application/json".toMediaType()
        private val LIVE = setOf(Status.PENDING, Status.REJECTED)
        private const val REISSUE_SEED = 14L

        val A = FakeFriendAccount(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-00000000000a"), "나", "ABCD2345")
        val B = FakeFriendAccount(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-00000000000b"), "민지", "BCDE3456")
        val C = FakeFriendAccount(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-00000000000c"), "서준", "CDEF4567")
    }
}
