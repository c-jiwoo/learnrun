package com.learnrun.consent;

import java.util.UUID;

/** 서버 동의 이력의 한 행. 응답에 없는 userId까지 들고 있어 소유 확인에 쓴다. */
public record StoredConsent(UUID userId, ConsentRecord record) {}
