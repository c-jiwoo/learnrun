package com.learnrun.auth;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;

public record RefreshRequest(
    @JsonProperty(required = true) @JsonSetter(nulls = Nulls.FAIL) String refreshToken) {
  @Override
  public String toString() {
    return "RefreshRequest(refreshToken=***)";
  }
}
