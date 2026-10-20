package com.learnrun.consent;

import java.util.UUID;
import org.springframework.lang.Nullable;

public record EffectiveConsent(
    ConsentKind kind, EffectiveStatus status, @Nullable UUID consentId) {}
