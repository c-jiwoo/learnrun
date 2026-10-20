package com.learnrun.auth;

import java.time.Instant;
import java.time.LocalDate;

/** 나이 확인 증거. 생년월일 원문은 담지 않는다(FR-005). */
public record AgeVerification(Instant verifiedAt, LocalDate verifiedOn) {}
