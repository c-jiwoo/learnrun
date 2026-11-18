package com.learnrun.shared.json;

import com.fasterxml.jackson.annotation.JacksonAnnotationsInside;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 요청 본문에서 빠지거나 null이면 안 되는 record 필드. 빠지거나 null이면 Jackson이 그 필드 경로로 실패시켜 400 VALIDATION_FAILED가 된다.
 * 필수 필드가 빠지거나 null이면 그 필드 경로가 붙은 400이 된다.
 *
 * <p>JSON null이 NullNode로 들어오는 {@code JsonNode} 필드는 {@code @JsonProperty(required = true)}만 쓴다.
 */
@Target({ElementType.ANNOTATION_TYPE, ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@JacksonAnnotationsInside
@JsonProperty(required = true)
@JsonSetter(nulls = Nulls.FAIL)
public @interface Required {}
