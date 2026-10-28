package com.learnrun.admin.auth;

import java.time.Instant;
import java.util.UUID;
import org.springframework.lang.Nullable;

/** 운영자 API 요청의 principal. 감사 로그에 그대로 옮긴다. */
public record AuthenticatedOperator(
    String subjectHash, UUID sessionId, @Nullable String email, Instant expiresAt) {}
