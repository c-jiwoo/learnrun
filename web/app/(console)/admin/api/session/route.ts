import { NextResponse, type NextRequest } from "next/server";
import { serverFetch, type ApiErrorBody } from "@/features/admin/api/admin-fetch";
import { clearAdminToken, readAdminToken, writeAdminToken } from "@/features/admin/session";

// 운영자 로그인 세션(016 research R2·R3). POST: challenge 발급, PUT: Google ID token 교환 뒤 쿠키, DELETE: 로그아웃.
// 브라우저가 부르는 경로라 Origin이 tailnet 호스트(ADMIN_ALLOWED_ORIGIN)가 아니면 거절한다.

function sameOrigin(request: NextRequest): boolean {
  const allowed = process.env.ADMIN_ALLOWED_ORIGIN;
  const origin = request.headers.get("origin");
  if (!allowed || !origin) return false;
  try {
    return new URL(origin).host === allowed;
  } catch {
    return false;
  }
}

function error(status: number, message: string, code?: string) {
  return NextResponse.json({ error: { code, message } }, { status });
}

async function relay(response: Response) {
  const body = (await response.json().catch(() => ({}))) as ApiErrorBody;
  return error(
    response.status,
    body.error?.message ?? "요청을 처리하지 못했어요.",
    body.error?.code,
  );
}

/** 서버에 닿지 못하면 502로 돌려준다. */
async function callServer(path: `/${string}`, init?: RequestInit): Promise<Response | null> {
  try {
    return await serverFetch(path, init);
  } catch {
    return null;
  }
}

const unreachable = () => error(502, "서버에 연결하지 못했어요. 잠시 뒤 다시 시도해 주세요.");

export async function POST(request: NextRequest) {
  if (!sameOrigin(request)) return error(403, "허용하지 않은 요청이에요.");
  const response = await callServer("/auth/challenges", { method: "POST" });
  if (!response) return unreachable();
  if (!response.ok) return relay(response);
  const { challengeId, nonce } = (await response.json()) as { challengeId: string; nonce: string };
  return NextResponse.json({ challengeId, nonce });
}

export async function PUT(request: NextRequest) {
  if (!sameOrigin(request)) return error(403, "허용하지 않은 요청이에요.");
  const body = (await request.json().catch(() => null)) as {
    challengeId?: unknown;
    idToken?: unknown;
  } | null;
  if (typeof body?.challengeId !== "string" || typeof body.idToken !== "string") {
    return error(400, "로그인 정보가 올바르지 않아요.");
  }
  const response = await callServer("/admin/auth/google", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ challengeId: body.challengeId, idToken: body.idToken }),
  });
  if (!response) return unreachable();
  if (!response.ok) return relay(response);
  const session = (await response.json()) as { token: string; operator: { email: string | null } };
  await writeAdminToken(session.token);
  return NextResponse.json({ email: session.operator.email });
}

export async function DELETE(request: NextRequest) {
  if (!sameOrigin(request)) return error(403, "허용하지 않은 요청이에요.");
  const token = await readAdminToken();
  if (token) {
    // 서버 로그아웃이 실패해도 쿠키는 지운다. 남은 세션은 8시간 뒤 만료된다.
    await callServer("/admin/auth/logout", {
      method: "POST",
      headers: { Authorization: `Bearer ${token}` },
    });
  }
  await clearAdminToken();
  return new NextResponse(null, { status: 204 });
}
