package com.learnrun.run;

import java.util.UUID;

/** runs:sync의 판정 쓰기 직전, 계정 잠금이 잡힌 항목 트랜잭션에서 호출한다. */
public interface RunJudgementVerifier {
  void verify(
      UUID userId,
      UUID runId,
      RunStart start,
      Tracking tracking,
      Report report,
      Judgement before,
      Judgement after);
}
