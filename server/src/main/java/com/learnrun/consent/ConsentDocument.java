package com.learnrun.consent;

import java.time.Instant;

public record ConsentDocument(
    ConsentKind kind,
    String textVersion,
    Instant effectiveAt,
    boolean requiredForSignup,
    String text) {}
