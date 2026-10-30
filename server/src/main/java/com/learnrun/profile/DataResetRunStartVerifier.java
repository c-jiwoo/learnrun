package com.learnrun.profile;

import com.learnrun.auth.AccountSessionReader;
import com.learnrun.auth.DataResetGuard;
import com.learnrun.run.RunStart;
import com.learnrun.run.RunStartVerifier;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ErrorCodes;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 기록 초기화(001 US7, FR-036) 전에 시작한 달리기는 새로 받지 않는다. 초기화 뒤 기기에 남은 outbox가 다시 올라와 지운 기록이 되살아나지 않게 한다. 계정
 * 잠금 안의 run start 처리에서 불려 초기화와 순서가 섞이지 않는다. 422 {@code DATA_RESET_STALE}이면 앱은 그 행을 버린다. start가 거절되면
 * 서버에 run이 없어 같은 run의 tracking·report·judgement도 404로 반영되지 않는다.
 */
@Component
@RequiredArgsConstructor
public class DataResetRunStartVerifier implements RunStartVerifier {
  /** 기기 시계와 서버 시계 차이를 봐 주는 폭. 이보다 더 앞선 시작만 초기화 전 run으로 본다. */
  public static final Duration CLOCK_TOLERANCE = Duration.ofMinutes(10);

  private final AccountSessionReader accounts;

  @Override
  public void verify(UUID userId, UUID runId, RunStart start) {
    // X-Data-Reset-At을 보낸 앱은 DataResetGuard가 이미 서버 값과 같은지 확인했다. 기기 시계가 느려도 정상 run을 버리지 않도록
    // 시작 시각은 헤더가 없는 이전 앱 요청에만 본다.
    if (sentResetHeader()) return;
    Instant resetAt = accounts.dataResetAt(userId);
    if (resetAt != null && start.startedAt().plus(CLOCK_TOLERANCE).isBefore(resetAt)) {
      throw new BusinessRuleException(
          ErrorCodes.DATA_RESET_STALE,
          "기록을 초기화하기 전에 시작한 달리기라 반영하지 않았어요.",
          Map.of("dataResetAt", resetAt.toString()));
    }
  }

  private static boolean sentResetHeader() {
    return RequestContextHolder.getRequestAttributes()
            instanceof ServletRequestAttributes attributes
        && attributes.getRequest().getHeader(DataResetGuard.HEADER) != null;
  }
}
