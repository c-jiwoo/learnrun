import "server-only";
import { redirect } from "next/navigation";
import { readAdminToken } from "../session";

// 운영자 API는 docker 네트워크 안에서만 부른다. 브라우저에는 이 주소가 나가지 않는다(016 research R1·R3).
const SERVER_BASE_URL = process.env.ADMIN_API_BASE_URL ?? "http://localhost:8080";

export type ApiErrorBody = { error?: { code?: string; message?: string; traceId?: string } };

export class AdminApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string | undefined,
    message: string,
    readonly traceId: string | undefined,
  ) {
    super(message);
  }
}

/** 서버 /api/v1 아래를 부른다. 로그인 전 요청(challenge 발급·로그인)에 쓴다. */
export async function serverFetch(path: `/${string}`, init?: RequestInit): Promise<Response> {
  return fetch(`${SERVER_BASE_URL}/api/v1${path}`, {
    ...init,
    cache: "no-store",
    headers: { Accept: "application/json", ...init?.headers },
  });
}

/**
 * 운영자 API(/api/v1/admin) 호출. 쿠키의 운영자 토큰을 붙인다. 토큰이 없거나 서버가 401을 주면 쿠키를 지우는 경로로 보내 다시
 * 로그인하게 한다. 그 밖의 오류는 AdminApiError로 던진다.
 */
export async function adminFetch<T>(path: `/${string}`, init?: RequestInit): Promise<T> {
  const token = await readAdminToken();
  if (!token) redirect("/admin/login");
  const response = await serverFetch(`/admin${path}`, {
    ...init,
    headers: {
      Authorization: `Bearer ${token}`,
      ...(init?.body ? { "Content-Type": "application/json" } : {}),
      ...init?.headers,
    },
  });
  if (response.status === 401) redirect("/admin/api/session/expired");
  if (response.status === 204) return undefined as T;
  const body: unknown = await response.json().catch(() => undefined);
  if (!response.ok) {
    const error = (body as ApiErrorBody | undefined)?.error;
    throw new AdminApiError(
      response.status,
      error?.code,
      error?.message ?? "요청을 처리하지 못했어요.",
      error?.traceId,
    );
  }
  return body as T;
}
