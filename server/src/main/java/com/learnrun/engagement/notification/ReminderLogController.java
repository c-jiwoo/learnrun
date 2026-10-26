package com.learnrun.engagement.notification;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.engagement.notification.ReminderLogService.LogInput;
import com.learnrun.shared.error.ValidationException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** {@code POST /me/reminder-logs:sync}(012 contracts/openapi.yaml ReminderLogBatch). */
@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class ReminderLogController {
  private static final int MAX_LOGS = 100;
  private final ReminderLogService service;

  @PostMapping("/reminder-logs:sync")
  public ReminderLogBatchResult sync(
      @AuthenticationPrincipal AuthenticatedUser user, @RequestBody ReminderLogBatch body) {
    if (body.logs() == null || body.logs().size() > MAX_LOGS) {
      throw new ValidationException("logs는 100개까지예요.", Map.of("parameter", "logs"));
    }
    var result =
        service.append(
            user.userId(),
            body.logs().stream()
                .map(
                    l ->
                        new LogInput(
                            l.deviceId(),
                            l.localDate(),
                            l.scheduledFor(),
                            l.firedAt(),
                            l.postedAt(),
                            l.outcome(),
                            l.runKindShown(),
                            l.lookbackIncluded(),
                            l.exact()))
                .toList());
    return new ReminderLogBatchResult(result.accepted(), result.lastSentOn());
  }

  public record ReminderLog(
      UUID deviceId,
      LocalDate localDate,
      Instant scheduledFor,
      Instant firedAt,
      @Nullable Instant postedAt,
      String outcome,
      @Nullable String runKindShown,
      boolean lookbackIncluded,
      boolean exact) {}

  public record ReminderLogBatch(UUID mutationId, List<ReminderLog> logs) {}

  public record ReminderLogBatchResult(int accepted, @Nullable LocalDate lastSentOn) {}
}
