package com.learnrun.consent;

import java.util.UUID;
import org.springframework.lang.Nullable;

public record ConsentDecision(
    boolean allowed, @Nullable UUID consentId, @Nullable ConsentDenial denial) {}
