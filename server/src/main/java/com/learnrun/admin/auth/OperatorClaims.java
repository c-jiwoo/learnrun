package com.learnrun.admin.auth;

import java.time.Instant;
import java.util.UUID;

/**
 * 운영자 JWT에서 꺼낸 값.
 *
 * @param subjectHash Google subject의 SHA-256 hex. 원본 subject는 토큰에 넣지 않는다.
 * @param sessionId {@code operator_sessions.id}.
 */
public record OperatorClaims(String subjectHash, UUID sessionId, Instant expiresAt) {}
