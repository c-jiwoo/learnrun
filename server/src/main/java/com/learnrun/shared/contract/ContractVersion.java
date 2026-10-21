package com.learnrun.shared.contract;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 공통 계약 버전. 서버는 1.0.0·1.1.0 payload를 모두 받는다(research 11절). */
public final class ContractVersion {
  public static final String V1_0_0 = "1.0.0";
  public static final String V1_1_0 = "1.1.0";
  public static final String CURRENT = V1_1_0;

  // 오류 메시지에 그대로 찍히므로 순서를 지킨다.
  public static final Set<String> SUPPORTED =
      Collections.unmodifiableSet(new LinkedHashSet<>(List.of(V1_0_0, V1_1_0)));

  private ContractVersion() {}

  public static boolean isSupported(String version) {
    return SUPPORTED.contains(version);
  }
}
