package com.learnrun.feedback.input;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code feedback/input-items-v3.json}(010 research R3·R4, 018 research R19·T118). 입력 항목 목록과 그 항목을
 * 고지한 001 {@code AI_FEEDBACK} 동의 문구 버전, 아직 동의 문구에 들어가지 않은 항목({@code pendingConsentUpdate})을 담는다.
 *
 * @param pendingConsentKeys 동의 문구 반영을 기다리는 항목. 비어 있지 않으면 외부 provider로 보내지 않는다(spec FR-008).
 */
public record InputItemsFile(
    String version, String consentTextVersion, List<String> keys, List<String> pendingConsentKeys) {
  public static final String CLASSPATH = "/feedback/input-items-v3.json";

  public InputItemsFile {
    keys = List.copyOf(keys);
    pendingConsentKeys = List.copyOf(pendingConsentKeys);
  }

  /** 동의 문구에 아직 설명되지 않은 항목이 있는지. */
  public boolean hasPendingConsentItems() {
    return !pendingConsentKeys.isEmpty();
  }

  public static InputItemsFile load(ObjectMapper objectMapper) {
    try (InputStream in = InputItemsFile.class.getResourceAsStream(CLASSPATH)) {
      if (in == null) {
        throw new IllegalStateException(CLASSPATH + "가 없다");
      }
      return read(objectMapper.readTree(in));
    } catch (IOException e) {
      throw new UncheckedIOException(CLASSPATH + "를 읽지 못했다", e);
    }
  }

  static InputItemsFile read(JsonNode root) {
    List<String> keys = new ArrayList<>();
    root.get("items").forEach(item -> keys.add(item.get("key").asText()));
    List<String> pending = new ArrayList<>();
    JsonNode update = root.get("pendingConsentUpdate");
    if (update != null && update.hasNonNull("keys")) {
      update.get("keys").forEach(key -> pending.add(key.asText()));
    }
    return new InputItemsFile(
        root.get("version").asText(), root.get("consentTextVersion").asText(), keys, pending);
  }
}
