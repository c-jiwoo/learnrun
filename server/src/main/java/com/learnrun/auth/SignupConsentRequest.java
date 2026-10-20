package com.learnrun.auth;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.learnrun.consent.ConsentKind;

public record SignupConsentRequest(
    @JsonProperty(required = true) @JsonSetter(nulls = Nulls.FAIL) ConsentKind kind,
    @JsonProperty(required = true) @JsonSetter(nulls = Nulls.FAIL) String textVersion,
    @JsonProperty(required = true) boolean agreed) {}
