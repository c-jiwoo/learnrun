package com.learnrun.auth;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import java.util.UUID;
import org.springframework.lang.Nullable;

/** openapi GoogleSignIn. */
public record GoogleSignInRequest(
    @JsonProperty(required = true) @JsonSetter(nulls = Nulls.FAIL) UUID challengeId,
    @JsonProperty(required = true) @JsonSetter(nulls = Nulls.FAIL) String idToken,
    @Nullable SignupRequest signup) {
  @Override
  public String toString() {
    return "GoogleSignInRequest(challengeId="
        + challengeId
        + ", idToken=***, signup="
        + signup
        + ")";
  }
}
