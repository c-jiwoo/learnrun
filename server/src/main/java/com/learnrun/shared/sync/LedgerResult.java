package com.learnrun.shared.sync;

/**
 * @param duplicate 같은 mutationId·body 재전송이면 true. 이때는 변경·이벤트 발행을 다시 하지 않는다.
 */
public record LedgerResult<T>(T response, boolean duplicate) {}
