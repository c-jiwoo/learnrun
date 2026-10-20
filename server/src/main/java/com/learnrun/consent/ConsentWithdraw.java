package com.learnrun.consent;

import com.learnrun.shared.json.Required;
import java.time.Instant;
import java.util.UUID;

public record ConsentWithdraw(@Required UUID mutationId, @Required Instant observedAt) {}
