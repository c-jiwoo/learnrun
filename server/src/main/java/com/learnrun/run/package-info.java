/**
 * run 동기화(openapi.yaml 1.1.0 run schema). 필드 이름은 계약과 같다.
 *
 * <p>{@code @Nullable}이 없는 record 구성 요소는 null을 받지 않는다. 각 영역 payload에서 키가 빠져도 되는 1.1.0 선택 필드는 {@link
 * com.learnrun.run.RunPayloadValidator}가 따로 들고 있고, 나머지는 null 허용이어도 키가 있어야 하는 required 필드다. 1.0.0
 * payload에서 빠진 선택 필드는 null·빈 목록으로 읽는다.
 */
package com.learnrun.run;
