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

function forbidden() {
  return NextResponse.json({ error: { message: "허용하지 않은 요청이에요." } }, { status: 403 });
}

async function relay(response: Response) {
  const body = (await response.json().catch(() => ({}))) as ApiErrorBody;
  return NextResponse.json(
    { error: { code: body.error?.code, message: body.error?.message } },
    {
      status: response.status,
    },
  );
}

export async function POST(request: NextRequest) {
  if (!sameOrigin(request)) return forbidden();
  const response = await serverFetch("/auth/challenges", { method: "POST" });
  if (!response.ok) return relay(response);
  const { challengeId, nonce } = (await response.json()) as { challengeId: string; nonce: string };
  return NextResponse.json({ challengeId, nonce });
}

export async function PUT(request: NextRequest) {
  if (!sameOrigin(request)) return forbidden();
  const { challengeId, idToken } = (await request.json()) as {
    challengeId?: string;
    idToken?: string;
  };
  const response = await serverFetch("/admin/auth/google", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ challengeId, idToken }),
  });
  if (!response.ok) return relay(response);
  const session = (await response.json()) as { token: string; operator: { email: string | null } };
  await writeAdminToken(session.token);
  return NextResponse.json({ email: session.operator.email });
}

export async function DELETE(request: NextRequest) {
  if (!sameOrigin(request)) return forbidden();
  const token = await readAdminToken();
  if (token) {
    await serverFetch("/admin/auth/logout", {
      method: "POST",
      headers: { Authorization: `Bearer ${token}` },
    });
  }
  await clearAdminToken();
  return new NextResponse(null, { status: 204 });
}
