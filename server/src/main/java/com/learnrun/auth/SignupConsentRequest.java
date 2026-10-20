package com.learnrun.auth;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.learnrun.consent.ConsentKind;
import com.learnrun.shared.json.Required;

public record SignupConsentRequest(
    @Required ConsentKind kind,
    @Required String textVersion,
    @JsonProperty(required = true) boolean agreed) {}
