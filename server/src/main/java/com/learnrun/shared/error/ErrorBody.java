package com.learnrun.shared.error;

import java.util.Map;

public record ErrorBody(String code, String message, String traceId, Map<String, ?> details) {}
