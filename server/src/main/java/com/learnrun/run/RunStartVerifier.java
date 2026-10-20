package com.learnrun.run;

import java.util.UUID;

/**
 * start를 처음 저장하기 직전에 다른 spec이 검증을 더하는 자리. 같은 트랜잭션 안에서 부른다. US5 T123이 시작 snapshot의 동의
 * 참조(aiConsentId·trainingConsentId)를 서버 이력으로 다시 확인하는 구현을 붙인다. 거절하려면 ApiException(422·409 등)을 던진다. 그
 * 항목만 실패하고 batch의 다른 항목은 계속 처리한다.
 */
public interface RunStartVerifier {
  void verify(UUID userId, UUID runId, RunStart start);
}
