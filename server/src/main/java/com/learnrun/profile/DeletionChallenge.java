package com.learnrun.profile;

import java.time.Instant;

/** openapi DeletionChallenge. */
public record DeletionChallenge(String confirmationToken, Instant expiresAt) {
  @Override
  public String toString() {
    return "DeletionChallenge(confirmationToken=***, expiresAt=" + expiresAt + ")";
  }
}
