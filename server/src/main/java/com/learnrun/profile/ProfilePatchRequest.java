package com.learnrun.profile;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.shared.json.Required;
import java.util.UUID;

/** openapi ProfilePatch. 생략과 명시적 null을 구분하려고 fields는 JSON 그대로 받는다. */
public record ProfilePatchRequest(@Required UUID mutationId, @Required ObjectNode fields) {}
