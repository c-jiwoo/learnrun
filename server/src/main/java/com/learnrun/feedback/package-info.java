/**
 * 010 AI 한 줄 피드백 서버. 달리기 report가 반영되면 요청 행을 만들고, 동의를 다시 확인한 뒤 허용 항목만 담은 입력으로 외부 언어 모델을 부르고, 문장을 검사해
 * 저장한다(specs/010-ai-feedback plan·research). 외부 호출은 {@code port.FeedbackProvider} 뒤에서만 한다.
 */
package com.learnrun.feedback;
