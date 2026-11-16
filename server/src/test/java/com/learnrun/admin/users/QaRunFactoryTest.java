package com.learnrun.admin.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.admin.AdminErrorCodes;
import com.learnrun.admin.AdminProperties;
import com.learnrun.run.Split;
import com.learnrun.shared.error.ApiException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class QaRunFactoryTest {
  @Test
  @DisplayName("구간 거리·시간 합은 입력과 같고 마지막 잔여 구간을 따로 둔다")
  void splitsAddUp() {
    QaRunFactory.Pacing pacing = new QaRunFactory.Pacing(5_300, 1_908_000, 2);

    var splits = pacing.splits();

    assertEquals(6, splits.size());
    assertEquals(300.0, splits.getLast().distanceMeters(), 1e-9);
    assertEquals(5_300, splits.stream().mapToDouble(Split::distanceMeters).sum(), 1e-9);
    assertEquals(1_908_000, splits.stream().mapToLong(Split::movingMs).sum());
    for (Split s : splits) {
      double ratio = s.paceSecPerKm() / 360.0;
      assertTrue(ratio > 0.95 && ratio < 1.05, "구간 페이스는 평균의 ±5% 안: " + s);
    }
  }

  @Test
  @DisplayName("거리와 시간은 서로 거꾸로 풀린다")
  void timeAndDistanceInvert() {
    QaRunFactory.Pacing pacing = new QaRunFactory.Pacing(3_000, 1_080_000, 0);

    assertEquals(0, pacing.timeAt(0));
    assertEquals(1_080_000, pacing.timeAt(3_000));
    assertEquals(1_500, pacing.distanceAt(pacing.timeAt(1_500)), 1.0);
    assertEquals(3_000, pacing.distanceAt(1_080_000), 1e-9);
  }

  @Test
  @DisplayName("1km가 안 되는 기록은 구간 하나이고 변동계수는 없다")
  void shortRun() {
    QaRunFactory.Pacing pacing = new QaRunFactory.Pacing(400, 150_000, 0);

    assertEquals(1, pacing.splits().size());
    assertEquals(400, pacing.splits().getFirst().distanceMeters(), 1e-9);
    assertNull(pacing.splitPaceCv());
  }

  @Test
  @DisplayName("설정으로 꺼 두면 다른 값을 보기 전에 403 QA_RUNS_DISABLED다")
  void disabled() {
    AdminQaRunService service =
        new AdminQaRunService(
            new AdminProperties("g", "j", "c", false),
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            org.mockito.Mockito.mock(
                org.springframework.transaction.PlatformTransactionManager.class));
    var request = new ActionRequests.InjectRuns(Instant.EPOCH, 5.0, 30, 1, 1, false, "QA");

    ApiException e =
        assertThrows(
            ApiException.class, () -> service.injectRuns(null, UUID.randomUUID(), request, "t"));

    assertEquals(HttpStatus.FORBIDDEN, e.getStatus());
    assertEquals(AdminErrorCodes.QA_RUNS_DISABLED, e.getCode());
  }
}
