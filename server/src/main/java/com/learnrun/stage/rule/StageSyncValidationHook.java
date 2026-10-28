package com.learnrun.stage.rule;

import com.learnrun.run.*;
import com.learnrun.stage.*;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class StageSyncValidationHook implements FoundationSyncHook, RunJudgementVerifier {
  private final StageRuleValidator validator;

  @Override
  public void beforeSave(UUID user, FoundationSnapshot before, FoundationPlan plan) {
    validator.foundation(user, before, plan);
  }

  @Override
  public void verify(
      UUID user,
      UUID run,
      RunStart start,
      Tracking tracking,
      Report report,
      Judgement before,
      Judgement after) {
    validator.judgement(user, run, start, tracking, report, before, after);
  }
}
