/**
 * 서버 API(/api/v1) 호출. 배포 환경에서는 nginx가 같은 도메인의 /api/를 서버로 넘기므로
 * NEXT_PUBLIC_API_BASE_URL을 비워 두면 상대 경로로 부른다. 로컬에서는 .env.local에 서버 주소를 적는다.
 */
const API_BASE_URL = process.env.NEXT_PUBLIC_API_BASE_URL ?? "";

export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly body: unknown,
  ) {
    super(`API 요청 실패: ${status}`);
  }
}

export async function apiFetch<T>(path: `/${string}`, init?: RequestInit): Promise<T> {
  const response = await fetch(`${API_BASE_URL}/api/v1${path}`, {
    ...init,
    headers: { Accept: "application/json", ...init?.headers },
  });
  const body: unknown = response.headers.get("content-type")?.includes("application/json")
    ? await response.json()
    : await response.text();
  if (!response.ok) throw new ApiError(response.status, body);
  return body as T;
}
