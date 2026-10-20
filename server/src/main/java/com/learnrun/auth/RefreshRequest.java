package com.learnrun.auth;

import com.learnrun.shared.json.Required;

public record RefreshRequest(@Required String refreshToken) {
  @Override
  public String toString() {
    return "RefreshRequest(refreshToken=***)";
  }
}
