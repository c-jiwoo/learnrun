package com.learnrun.profile;

import java.time.Instant;
import java.util.UUID;
import org.springframework.lang.Nullable;

public record UserView(
    UUID id,
    String provider,
    String nickname,
    Instant createdAt,
    @Nullable Instant deletionRequestedAt,
    String status,
    // 001 US7 마지막 기록 초기화 시각. 초기화 응답을 놓친 기기가 다시 열 때 이 값으로 헤더 기준을 맞춘다(FR-036).
    @Nullable Instant dataResetAt,
    // 019 FR-019(001 계약 1.8.0). 본인 프로필 사진 주소(/api/v1/me/avatar?v={etag}). 사진이 없으면 null.
    @Nullable String avatarUrl) {}
