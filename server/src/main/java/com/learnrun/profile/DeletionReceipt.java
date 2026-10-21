package com.learnrun.profile;

import java.time.Instant;

/** openapi DeletionReceipt. */
public record DeletionReceipt(Instant deletionRequestedAt, Instant purgeAt) {}
