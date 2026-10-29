import "server-only";

// Loki·Prometheus HTTP API를 어드민 웹 서버에서만 부른다(016 research R13, contracts/observability.md).
// 주소는 관측 compose 네트워크 안 이름이고 브라우저로 나가지 않는다. GET만 쓴다.
const TIMEOUT_MS = 10_000;

export type ObservabilitySource = "loki" | "prometheus";

/**
 * unavailable: 연결 실패·timeout·5xx(저장소가 내려감). query: 4xx·응답 모양이 다름(조회문·저장소 설정 문제).
 * 화면은 unavailable이면 "연결할 수 없어요", query면 "불러오지 못했어요"를 보인다.
 */
export class ObservabilityError extends Error {
  constructor(
    readonly source: ObservabilitySource,
    readonly kind: "unavailable" | "query",
    message: string,
  ) {
    super(message);
  }
}

export async function observabilityGet(
  source: ObservabilitySource,
  baseUrl: string,
  path: `/${string}`,
  params: Record<string, string>,
): Promise<unknown> {
  const url = new URL(path, baseUrl);
  for (const [key, value] of Object.entries(params)) url.searchParams.set(key, value);
  let response: Response;
  try {
    response = await fetch(url, {
      cache: "no-store",
      headers: { Accept: "application/json" },
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
  } catch (error) {
    throw new ObservabilityError(source, "unavailable", `${source} 연결 실패: ${String(error)}`);
  }
  if (response.status >= 500) {
    throw new ObservabilityError(source, "unavailable", `${source} ${response.status}`);
  }
  const body: unknown = await response.json().catch(() => undefined);
  if (!response.ok || (body as { status?: string } | undefined)?.status !== "success") {
    const detail = (body as { error?: string } | undefined)?.error ?? response.status;
    throw new ObservabilityError(source, "query", `${source} 조회 실패: ${detail}`);
  }
  return body;
}
