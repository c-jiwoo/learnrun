package com.learnrun.profile;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;

/** openapi ProfilePatch. 생략과 명시적 null을 구분하려고 fields는 JSON 그대로 받는다. */
public record ProfilePatchRequest(
    @JsonProperty(required = true) @JsonSetter(nulls = Nulls.FAIL) UUID mutationId,
    @JsonProperty(required = true) @JsonSetter(nulls = Nulls.FAIL) ObjectNode fields) {}
