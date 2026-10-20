package com.learnrun.auth;

public record GoogleIdentity(String subject, String nonce) {
  @Override
  public String toString() {
    return "GoogleIdentity(subject=" + subject + ", nonce=***)";
  }
}
