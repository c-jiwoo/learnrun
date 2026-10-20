package com.learnrun.profile;

import java.time.Instant;
import java.util.UUID;

public record Profile(
    UUID userId, ProfileFields fields, boolean watchConnected, long revision, Instant updatedAt) {}
