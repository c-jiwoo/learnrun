package com.learnrun.auth;

import com.learnrun.shared.json.Required;
import java.util.UUID;
import org.springframework.lang.Nullable;

/** openapi GoogleSignIn. */
public record GoogleSignInRequest(
    @Required UUID challengeId, @Required String idToken, @Nullable SignupRequest signup) {
  @Override
  public String toString() {
    return "GoogleSignInRequest(challengeId="
        + challengeId
        + ", idToken=***, signup="
        + signup
        + ")";
  }
}
