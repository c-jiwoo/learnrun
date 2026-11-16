package com.learnrun.admin.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.MeasurementEndReason;
import com.learnrun.stage.rule.StageIds;
import com.learnrun.stage.rule.StageRuleValidator;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** S15P31E104-632: QA 첫 측정 값이 앱 규칙과 같은지 본다. 서버 검증 통과는 AdminQaRunIntegrationTest가 본다. */
class QaAssessmentFactoryTest {
  private static final UUID USER = UUID.fromString("1682a718-c91e-46a6-8571-9e23536c2300");
  private static final Instant START = Instant.parse("2026-11-12T00:00:00Z");

  @Test
  @DisplayName("여정 id는 앱 LadderIds.journeyId와 같은 이름(journey-v1:사다리 id)의 UUIDv5다")
  void journeyIdMatchesAndroid() {
    // 개발 서버에서 앱이 만든 첫 여정(사다리 d01f5d7f…, 여정 00b78025…).
    assertEquals(
        UUID.fromString("00b78025-05ff-59dc-b88b-f98cf5a604ae"),
        StageIds.journey(UUID.fromString("d01f5d7f-1000-5c19-9cde-e08c64d1c426")));
  }

  @Test
  @DisplayName("35분 프로필은 20분 측정으로 늘리기 여정을 만들고 여정 목표를 0.1km 단위 최종 목표로 둔다")
  void extendWithoutFinalTarget() {
    var profile =
        new QaAssessmentFactory.ProfileInput(
            Axis.DURATION, new Goal(Axis.DURATION, 2_100_000L, null, null, null, null), null, 2);

    var plan = QaAssessmentFactory.plan(USER, profile, START, 360, null);

    assertEquals(QaAssessmentFactory.MEASURE_MS, plan.measurement().sustainedMs());
    assertEquals(MeasurementEndReason.USER, plan.measurement().endReason());
    assertEquals(JourneyKind.EXTEND, plan.ladder().kind());
    assertEquals(2_100_000L, plan.ladder().fixedDurationMs());
    assertFalse(plan.ladder().intermediateGoal());
    Goal journeyGoal = plan.ladder().journeyGoal();
    assertEquals(journeyGoal.distanceMeters(), plan.ladder().finalTargetDistanceMeters());
    assertEquals(0, Math.round(journeyGoal.distanceMeters()) % 100);
    assertEquals(journeyGoal.distanceMeters(), plan.profileGoal().goal().distanceMeters());
    assertEquals(StageIds.ladder(USER, plan.awaiting().id()), plan.ladder().id());
    assertEquals(plan.ladder().journeyId(), plan.stage().journeyId());
    assertTrue(plan.ladder().appliedAt().isAfter(plan.tracking().endedAt()));
    assertTrue(
        plan.awaiting().reason().matches("[0-9.]+km를 20분에 달렸으니 35분 동안 [0-9.]+km부터 시작해요"),
        plan.awaiting().reason());
  }

  @Test
  @DisplayName("느린 기록이어도 1단계가 걷기 기준보다 느리지 않게 측정 페이스를 맞춘다")
  void neverHold() {
    var profile =
        new QaAssessmentFactory.ProfileInput(
            Axis.DURATION, new Goal(Axis.DURATION, 7_200_000L, null, null, null, null), null, 3);

    var plan = QaAssessmentFactory.plan(USER, profile, START, 1_100, null);

    Goal first = plan.ladder().firstStageGoal();
    assertEquals(JourneyKind.EXTEND, plan.ladder().kind());
    assertTrue(
        first.durationMs() / first.distanceMeters() < StageRuleValidator.WALKING_PACE_SEC_PER_KM);
  }

  @Test
  @DisplayName("이유 문구는 앱 AssessmentText와 같은 표시 형식이다")
  void phrases() {
    assertEquals("14분 50초", QaAssessmentFactory.duration(890_000));
    assertEquals("30초", QaAssessmentFactory.duration(30_000));
    assertEquals("1.68km", QaAssessmentFactory.distance(1682.0));
    assertEquals("5km", QaAssessmentFactory.distance(5000.0));
    assertEquals("280m", QaAssessmentFactory.distance(280.4));
  }
}
