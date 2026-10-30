package com.learnrun.shared.time;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import org.springframework.lang.Nullable;

/**
 * 계약 시각 정밀도는 밀리초다. 요청으로 받은 값(MillisInstantConfig)과 DB에서 읽은 값을 모두 여기서 자른다. PostgreSQL timestamptz는
 * 마이크로초까지 저장하므로, 수정 전에 마이크로초로 저장된 행도 앱이 Room(epoch millis)에서 다시 보낸 값과 equals로 같게 비교된다.
 */
public final class ContractInstants {
  private ContractInstants() {}

  @Nullable
  public static Instant millis(@Nullable Instant value) {
    return value == null ? null : value.truncatedTo(ChronoUnit.MILLIS);
  }

  /** timestamptz 컬럼을 밀리초로 잘라 읽는다. NULL이면 null이다. */
  @Nullable
  public static Instant read(ResultSet rs, String column) throws SQLException {
    OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
    return value == null ? null : millis(value.toInstant());
  }
}
