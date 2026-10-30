package com.learnrun.profile;

import com.learnrun.auth.AccountSessionReader;
import com.learnrun.run.RunStart;
import com.learnrun.run.RunStartVerifier;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ErrorCodes;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 기록 초기화(001 US7, FR-036) 전에 시작한 달리기는 새로 받지 않는다. 초기화 뒤 기기에 남은 outbox가 다시 올라와 지운 기록이 되살아나지 않게 한다. 계정
 * 잠금 안의 run start 처리에서 불려 초기화와 순서가 섞이지 않는다. 422 {@code DATA_RESET_STALE}이면 앱은 그 행을 버린다. start가 거절되면
 * 서버에 run이 없어 같은 run의 tracking·report·judgement도 404로 반영되지 않는다.
 */
@Component
@RequiredArgsConstructor
public class DataResetRunStartVerifier implements RunStartVerifier {
  private final AccountSessionReader accounts;

  @Override
  public void verify(UUID userId, UUID runId, RunStart start) {
    Instant resetAt = accounts.dataResetAt(userId);
    if (resetAt != null && start.startedAt().isBefore(resetAt)) {
      throw new BusinessRuleException(
          ErrorCodes.DATA_RESET_STALE,
          "기록을 초기화하기 전에 시작한 달리기라 반영하지 않았어요.",
          Map.of("dataResetAt", resetAt.toString()));
    }
  }
}
