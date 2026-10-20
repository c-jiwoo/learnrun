package com.learnrun.auth;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import java.time.LocalDate;
import java.util.List;

/** openapi Signup. birthDate는 나이 확인에만 쓰고 저장·로그하지 않는다(FR-005). */
public record SignupRequest(
    @JsonProperty(required = true) @JsonSetter(nulls = Nulls.FAIL) String nickname,
    @JsonProperty(required = true) @JsonSetter(nulls = Nulls.FAIL) LocalDate birthDate,
    @JsonProperty(required = true) @JsonSetter(nulls = Nulls.FAIL)
        List<SignupConsentRequest> consents) {
  @Override
  public String toString() {
    return "SignupRequest(nickname=" + nickname + ", birthDate=***, consents=" + consents + ")";
  }
}
