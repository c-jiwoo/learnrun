// 서버 LogRedactor와 Alloy가 이미 거른 로그다. 그 앞에서 찍힌 평문 줄(JVM 오류 등)에 대비해 화면에 내보내기 전에
// token 모양만 한 번 더 가린다. 패턴은 infra/observability/alloy/config.alloy의 stage.replace와 같다(016 research R13).
const JWT = /eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]*/g;
const BEARER = /bearer\s+[A-Za-z0-9._~+/=-]+/gi;

export const REDACTED = "[REDACTED]";

export function redactForDisplay(text: string): string {
  return text.replace(JWT, REDACTED).replace(BEARER, REDACTED);
}
