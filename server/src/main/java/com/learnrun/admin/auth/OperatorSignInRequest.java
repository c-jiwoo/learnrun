package com.learnrun.admin.auth;

import com.learnrun.shared.json.Required;
import java.util.UUID;

/** contracts/openapi.yaml operatorSignIn 요청. */
public record OperatorSignInRequest(@Required UUID challengeId, @Required String idToken) {
  @Override
  public String toString() {
    return "OperatorSignInRequest(challengeId=" + challengeId + ", idToken=***)";
  }
}
