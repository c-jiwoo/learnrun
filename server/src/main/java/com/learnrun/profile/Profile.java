package com.learnrun.profile;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

// 저장한 응답을 다시 읽을 때(MutationLedger 재전송) 고정값 watchConnected는 버린다.
@JsonIgnoreProperties(value = "watchConnected", allowGetters = true)
public record Profile(UUID userId, ProfileFields fields, long revision, Instant updatedAt) {

  /**
   * 구버전 앱 호환용 고정값. 워치 연결 이력을 지워(S15P31E104-622) DB 열은 없지만, 계약에 읽기용(deprecated)으로 남아 있고 이미 배포된 앱은
   * 응답의 이 필드를 필수로 읽으므로 항상 false로 내보낸다.
   */
  @JsonProperty("watchConnected")
  public boolean watchConnected() {
    return false;
  }
}
