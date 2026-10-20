package com.learnrun.run;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.lang.Nullable;

/** DTO record의 컬렉션 복사. 읽기 전용으로 감싸되 null 원소와 키 순서는 그대로 둔다. null 목록은 null로 남겨 required 검사가 잡게 한다. */
final class RunCollections {
  private RunCollections() {}

  @Nullable
  static <T> List<T> copyOrNull(@Nullable List<T> list) {
    return list == null ? null : Collections.unmodifiableList(new ArrayList<>(list));
  }

  static <T> List<T> copyOrEmpty(@Nullable List<T> list) {
    return list == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(list));
  }

  @Nullable
  static <K, V> Map<K, V> copyOrNull(@Nullable Map<K, V> map) {
    return map == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(map));
  }
}
