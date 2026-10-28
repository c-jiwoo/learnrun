import { NextResponse, type NextRequest } from "next/server";
import { serverFetch } from "@/features/admin/api/admin-fetch";
import { clearAdminToken, readAdminToken, writeAdminToken } from "@/features/admin/session";

// 운영자 세션(016 research R2·R3). GET: tailnet 신원으로 로그인해 쿠키를 쓰고 원래 화면으로 보낸다. DELETE: 로그아웃.
// tailscale serve는 tailnet 사용자 요청에 Tailscale-User-Login을 붙이고 클라이언트가 보낸 같은 헤더는 지운다.
// 어드민 웹은 127.0.0.1에만 publish하므로 이 헤더는 tailscale serve만 넣을 수 있다(research R1).
const TAILNET_LOGIN_HEADER = "tailscale-user-login";

function tailnetLogin(request: NextRequest): string | undefined {
  const login = request.headers.get(TAILNET_LOGIN_HEADER)?.trim();
  if (login) return login;
  // 로컬 개발에는 tailscale serve가 없어 env 값을 쓴다. production 빌드에서는 쓰지 않는다.
  if (process.env.NODE_ENV !== "production") {
    return process.env.ADMIN_DEV_OPERATOR_LOGIN?.trim() || undefined;
  }
  return undefined;
}

// redirect는 절대 주소가 필요한데 tailscale serve 뒤에서는 request.url의 host·scheme이 내부 값일 수 있어 경로만 쓴다.
function redirectTo(location: string) {
  return new NextResponse(null, { status: 303, headers: { Location: location } });
}

const loginNotice = (error: string) => redirectTo(`/admin/login?error=${error}`);

/** proxy.ts가 넘긴 원래 경로. 다른 사이트로 보내지 않게 어드민 화면 경로만 받는다. */
function returnPath(request: NextRequest): string {
  const next = request.nextUrl.searchParams.get("next");
  if (
    next &&
    (next === "/admin" || next.startsWith("/admin/") || next.startsWith("/admin?")) &&
    !next.startsWith("/admin/api") &&
    !next.startsWith("/admin/login")
  ) {
    return next;
  }
  return "/admin";
}

export async function GET(request: NextRequest) {
  const login = tailnetLogin(request);
  if (!login) return loginNotice("no-identity");
  const secret = process.env.ADMIN_WEB_SECRET;
  if (!secret) return loginNotice("unavailable");
  let response: Response;
  try {
    response = await serverFetch("/admin/auth/tailnet", {
      method: "POST",
      headers: { "Content-Type": "application/json", "X-Admin-Web-Secret": secret },
      body: JSON.stringify({ login }),
    });
  } catch {
    return loginNotice("unavailable");
  }
  if (response.status === 403) return loginNotice("forbidden");
  if (!response.ok) return loginNotice("unavailable");
  const session = (await response.json()) as { token: string };
  await writeAdminToken(session.token);
  return redirectTo(returnPath(request));
}

// 로그아웃은 브라우저 fetch로만 부른다. Origin이 tailnet 호스트(ADMIN_ALLOWED_ORIGIN)가 아니면 거절한다.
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

export async function DELETE(request: NextRequest) {
  if (!sameOrigin(request)) {
    return NextResponse.json({ error: { message: "허용하지 않은 요청이에요." } }, { status: 403 });
  }
  const token = await readAdminToken();
  if (token) {
    // 서버 로그아웃이 실패해도 쿠키는 지운다. 남은 세션은 8시간 뒤 만료된다.
    await serverFetch("/admin/auth/logout", {
      method: "POST",
      headers: { Authorization: `Bearer ${token}` },
    }).catch(() => undefined);
  }
  await clearAdminToken();
  return new NextResponse(null, { status: 204 });
}
