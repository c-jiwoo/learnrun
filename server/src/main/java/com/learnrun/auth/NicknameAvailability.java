package com.learnrun.auth;

import org.springframework.lang.Nullable;

/** {@code GET /nicknames/availability} 응답. 쓸 수 있으면 reason은 null이다. */
public record NicknameAvailability(boolean available, @Nullable Reason reason) {
  public enum Reason {
    TAKEN,
    INVALID
  }

  static NicknameAvailability ok() {
    return new NicknameAvailability(true, null);
  }

  static NicknameAvailability unavailable(Reason reason) {
    return new NicknameAvailability(false, reason);
  }
}
