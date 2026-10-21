package com.learnrun.consent;

import com.learnrun.shared.json.Required;
import java.time.Instant;
import java.util.UUID;
import org.springframework.lang.Nullable;

public record ConsentCreate(
    @Required UUID mutationId,
    @Required ConsentKind kind,
    @Required String textVersion,
    // 1.1.0. 기기에서 동의한 시각. 없으면 서버 수신 시각을 agreedAt으로 쓴다.
    @Nullable Instant agreedObservedAt) {}
