import "server-only";
import { adminFetch } from "../api/admin-fetch";

/**
 * 로그·지표를 조회하기 전에 운영자 세션을 서버에서 확인한다(spec FR-031, research R13). proxy는 쿠키가 있는지만 보므로
 * 이 확인 없이 Loki·Prometheus를 부르면 아무 쿠키로도 로그가 보인다. 세션이 없거나 만료면 adminFetch가 다시 들어가기로 보낸다.
 */
export async function requireOperator(): Promise<void> {
  await adminFetch<{ email: string | null }>("/me");
}
