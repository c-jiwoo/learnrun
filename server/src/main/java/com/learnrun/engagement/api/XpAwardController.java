package com.learnrun.engagement.api;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.engagement.xp.XpAwardEntity;
import com.learnrun.engagement.xp.XpAwardEntity.XpLine;
import com.learnrun.engagement.xp.XpAwardRepository;
import com.learnrun.engagement.xp.XpAwardService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** {@code GET /me/xp-awards}(012 openapi XpAwardPage). 조회 전에 빠진 적립을 메운다(T022 reconcile). */
@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class XpAwardController {
  static final String STREAM = "xp-awards";
  private final XpAwardRepository awards;
  private final XpAwardService service;

  @GetMapping("/xp-awards")
  public XpAwardPage list(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestParam(name = "cursor", required = false) @Nullable String cursor,
      @RequestParam(name = "limit", defaultValue = "100") int limit) {
    EngagementCursor.checkLimit(limit);
    UUID userId = user.userId();
    long after = EngagementCursor.decode(userId, STREAM, cursor);
    service.reconcile(userId);
    List<XpAwardEntity> rows = awards.findChanges(userId, after, limit + 1);
    boolean hasMore = rows.size() > limit;
    List<XpAwardEntity> page = hasMore ? rows.subList(0, limit) : rows;
    long last = page.isEmpty() ? after : page.get(page.size() - 1).getChangeSeq();
    return new XpAwardPage(
        page.stream().map(XpAwardController::view).toList(),
        EngagementCursor.encode(userId, STREAM, last),
        hasMore);
  }

  private static XpAwardView view(XpAwardEntity e) {
    return new XpAwardView(
        e.getId(),
        e.getRunId(),
        e.getRunKind(),
        e.getLines(),
        e.getAmount(),
        e.getBelongingWeek(),
        e.getRuleVersion(),
        e.getEarnedAt(),
        e.getRevision(),
        e.getUpdatedAt());
  }

  public record XpAwardView(
      UUID id,
      UUID runId,
      String runKind,
      List<XpLine> lines,
      int amount,
      LocalDate belongingWeek,
      String ruleVersion,
      Instant earnedAt,
      long revision,
      Instant updatedAt) {}

  public record XpAwardPage(List<XpAwardView> items, String nextCursor, boolean hasMore) {}
}
