package com.learnrun.auth;

import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ValidationException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 만 14세 미만 가입 차단(FR-005). 만 나이는 서버 날짜(Asia/Seoul) 기준이다(research 4절). */
@Component
@RequiredArgsConstructor
public class AgePolicy {
  public static final int MINIMUM_AGE = 14;
  public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

  private final Clock clock;

  public AgeVerification verify(LocalDate birthDate) {
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    LocalDate today = now.atZone(ZONE).toLocalDate();
    if (birthDate.isAfter(today)) {
      throw new ValidationException("생년월일을 다시 확인해 주세요.", Map.of("field", "birthDate"));
    }
    if (Period.between(birthDate, today).getYears() < MINIMUM_AGE) {
      throw new BusinessRuleException(
          AuthErrorCodes.AGE_RESTRICTED, "만 14세 이상만 가입할 수 있어요.", Map.of());
    }
    return new AgeVerification(now, today);
  }
}
