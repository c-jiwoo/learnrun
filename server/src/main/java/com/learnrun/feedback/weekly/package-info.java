/**
 * 018 주간 리포트 서버. 사용자 시간대 기준 월요일 03:00부터 지난주 리포트를 사용자·주당 하나 만들고, 서버가 계산한 수치 요약·짚어보기 카드에 검사를 통과한 AI
 * 글만 붙인다(specs/018-ai-report plan·research R4~R13). 외부 호출은 010과 같은 {@code port.FeedbackProvider}
 * 뒤에서만 한다.
 */
package com.learnrun.feedback.weekly;
