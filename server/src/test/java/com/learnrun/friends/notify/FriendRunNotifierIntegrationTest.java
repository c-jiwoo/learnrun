package com.learnrun.friends.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.friends.FriendsApiTestSupport;
import com.learnrun.run.BatchItemResult;
import com.learnrun.run.BatchItemStatus;
import com.learnrun.run.RunBatch;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.TestAccount;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * T044: 001 run 동기화로 TRACKING이 반영되면 친구에게 알림을 보낸다(research R1·R2). 받기를 끈 사람·양방향 차단·삭제 대기 계정은 빠지고, 같은
 * run의 보충 재반영은 무시한다. 짧은 run 뒤 같은 날 대상 run은 보내고, 공개를 켠 뒤의 run부터 보낸다. 닉네임은 판정 시점 값이다.
 */
class FriendRunNotifierIntegrationTest extends FriendsApiTestSupport {
  @Autowired RunSyncService runSync;

  @Test
  void 친구에게만_보내고_받기를_끈_사람_차단_삭제_대기_계정은_빠진다() {
    TestAccount runner = publicRunner();
    TestAccount b = friendOf(runner);
    TestAccount muted = friendOf(runner);
    TestAccount blockedByRunner = friendOf(runner);
    TestAccount blocker = friendOf(runner);
    TestAccount leaving = friendOf(runner);
    createAccount();
    jdbc.update(
        "UPDATE user_profiles SET friend_notification_receive = false WHERE user_id = ?",
        muted.userId());
    insertBlock(runner.userId(), blockedByRunner.userId());
    insertBlock(blocker.userId(), runner.userId());
    jdbc.update(
        """
        UPDATE users SET status = 'DELETION_PENDING', deletion_requested_at = now(),
            purge_at = now() + interval '30 days' WHERE id = ?""",
        leaving.userId());
    pushes().clear();

    UUID runId = run(runner, Duration.ofMinutes(32));

    assertEquals(Set.of(b.userId()), recipients());
    assertEquals("SENT", outcome(runId));
    FriendPushMessage message = pushes().sent().get(0).message();
    assertEquals(FriendPushMessage.Type.FRIEND_RUN_FINISHED, message.type());
    assertEquals(32, message.minutes());
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT recipient_count FROM friend_run_daily WHERE run_id = ?", Integer.class, runId));
  }

  @Test
  void 같은_run의_보충_재반영은_다시_판정하지_않는다() {
    TestAccount runner = publicRunner();
    friendOf(runner);
    Instant ended = Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.SECONDS);
    UUID runId = run(runner, Duration.ofMinutes(30), ended);
    pushes().clear();

    // 009 GAP 보충처럼 종료 뒤 묶음 하나만 더한 TRACKING 재반영
    ObjectNode supplemented = tracking(ended, Duration.ofMinutes(30));
    supplemented.set("gapSplits", objectMapper.valueToTree(List.of(RunSamples.split(0))));
    sync(runner, item(runId, "tracking", supplemented, 1));

    assertEquals(List.of(), pushTypes());
    assertEquals("SENT", outcome(runId));
  }

  @Test
  void 짧은_run_뒤_같은_날_대상_run은_보내고_그_다음_run은_보내지_않는다() {
    TestAccount runner = publicRunner();
    friendOf(runner);
    UUID shortRun = run(runner, Duration.ofMinutes(4));
    UUID target = run(runner, Duration.ofMinutes(20));
    UUID third = run(runner, Duration.ofMinutes(25));

    assertEquals("SKIPPED_SHORT", outcome(shortRun));
    assertEquals("SENT", outcome(target));
    assertEquals("SKIPPED_DAY_USED", outcome(third));
    assertEquals(1, pushTypes().size());
  }

  @Test
  void 비공개였다가_공개를_켜면_그_다음_run부터_보낸다() {
    TestAccount runner = createAccount();
    friendOf(runner);
    UUID privateRun = run(runner, Duration.ofMinutes(30));
    assertEquals("SKIPPED_PRIVATE", outcome(privateRun));
    assertEquals(List.of(), pushTypes());

    makePublic(runner);
    UUID next = run(runner, Duration.ofMinutes(30));

    assertEquals("SENT", outcome(next));
    assertEquals(1, pushTypes().size());
  }

  @Test
  void 종료_6시간_넘어_반영되면_늦은_반영이고_닉네임은_판정_시점_값이다() {
    TestAccount runner = publicRunner();
    friendOf(runner);
    UUID late = run(runner, Duration.ofMinutes(30), Instant.now().minus(Duration.ofHours(7)));
    assertEquals("SKIPPED_LATE", outcome(late));

    jdbc.update("UPDATE users SET nickname = '민지' WHERE id = ?", runner.userId());
    run(runner, Duration.ofMinutes(30));

    assertEquals("민지", pushes().sent().get(0).message().nickname());
  }

  @Test
  void 종료_시각이_없는_TRACKING은_판정하지_않는다() {
    TestAccount runner = publicRunner();
    friendOf(runner);
    UUID runId = UUID.randomUUID();
    Instant startedAt = Instant.now().minus(Duration.ofMinutes(40)).truncatedTo(ChronoUnit.SECONDS);

    sync(
        runner,
        item(runId, "start", RunSamples.start(startedAt), 0),
        item(runId, "tracking", RunSamples.tracking(null, null), 0));

    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM friend_run_checks WHERE run_id = ?", Integer.class, runId));
  }

  private TestAccount publicRunner() {
    TestAccount runner = createAccount();
    makePublic(runner);
    return runner;
  }

  private void makePublic(TestAccount account) {
    jdbc.update(
        "UPDATE user_profiles SET friend_notification_public = true WHERE user_id = ?",
        account.userId());
  }

  private TestAccount friendOf(TestAccount runner) {
    TestAccount friend = createAccount();
    insertFriendship(runner.userId(), friend.userId());
    return friend;
  }

  private void insertBlock(UUID blocker, UUID blocked) {
    jdbc.update(
        "INSERT INTO friend_blocks (blocker_id, blocked_id, created_at) VALUES (?, ?, now())",
        blocker,
        blocked);
  }

  private UUID run(TestAccount runner, Duration moving) {
    return run(runner, moving, Instant.now().minusSeconds(60));
  }

  // 시작·종료가 하루 안에 들어가게 종료 40분 전에 시작한 run을 001 동기화로 넣는다.
  private UUID run(TestAccount runner, Duration moving, Instant endedAt) {
    UUID runId = UUID.randomUUID();
    Instant ended = endedAt.truncatedTo(ChronoUnit.SECONDS);
    Instant startedAt = ended.minus(Duration.ofMinutes(40));
    sync(
        runner,
        item(runId, "start", RunSamples.start(startedAt), 0),
        item(runId, "tracking", tracking(ended, moving), 0));
    return runId;
  }

  private ObjectNode tracking(Instant endedAt, Duration moving) {
    ObjectNode tracking = objectMapper.valueToTree(RunSamples.tracking(endedAt, true));
    tracking.put("movingMs", moving.toMillis());
    tracking.put("elapsedMs", Math.max(moving.toMillis(), 60_000));
    tracking.putNull("goalCompletedAt");
    tracking.put("completed", false);
    return tracking;
  }

  private ObjectNode item(UUID runId, String section, Object payload, long baseRevision) {
    return RunSamples.item(objectMapper, runId, section, payload, baseRevision);
  }

  private void sync(TestAccount account, ObjectNode... items) {
    RunBatch body;
    try {
      body = objectMapper.treeToValue(RunSamples.batch(objectMapper, items), RunBatch.class);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
    for (BatchItemResult result : runSync.sync(account.userId(), body, "test").results()) {
      assertTrue(result.status() == BatchItemStatus.APPLIED, result.toString());
    }
  }

  private Set<UUID> recipients() {
    return pushes().sent().stream()
        .map(sent -> sent.message().recipientId())
        .collect(Collectors.toSet());
  }

  private String outcome(UUID runId) {
    return jdbc.queryForObject(
        "SELECT outcome FROM friend_run_checks WHERE run_id = ?", String.class, runId);
  }
}
