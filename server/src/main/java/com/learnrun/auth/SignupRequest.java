package com.learnrun.auth;

import com.learnrun.shared.json.Required;
import java.time.LocalDate;
import java.util.List;

/** openapi Signup. birthDate는 나이 확인에만 쓰고 저장·로그하지 않는다(FR-005). */
public record SignupRequest(
    @Required String nickname,
    @Required LocalDate birthDate,
    @Required List<SignupConsentRequest> consents) {
  @Override
  public String toString() {
    return "SignupRequest(nickname=" + nickname + ", birthDate=***, consents=" + consents + ")";
  }
}
