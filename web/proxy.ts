import { NextResponse, type NextRequest } from "next/server";
import { ADMIN_SESSION_COOKIE } from "@/features/admin/session-cookie";

// 016 어드민 접근 관문(research R3·R4). 공개 웹 배포처럼 ADMIN_CONSOLE_ENABLED가 true가 아니면 /admin은 없는 경로다.
// 켜져 있으면 세션 쿠키가 없는 요청을 tailnet 신원 로그인(GET /admin/api/session)으로 넘긴다. 쿠키 값 검증은 서버 API가 한다.
const PUBLIC_ADMIN_PATHS = ["/admin/login", "/admin/api/session"];

export function proxy(request: NextRequest) {
  if (process.env.ADMIN_CONSOLE_ENABLED !== "true") {
    return new NextResponse(null, { status: 404 });
  }
  const { pathname } = request.nextUrl;
  const isPublic = PUBLIC_ADMIN_PATHS.some(
    (path) => pathname === path || pathname.startsWith(`${path}/`),
  );
  if (!isPublic && !request.cookies.has(ADMIN_SESSION_COOKIE)) {
    // redirect는 절대 주소가 필요한데 tailscale serve 뒤에서는 request.url의 host·scheme이 내부 값일 수 있다.
    // 주소는 그대로 두고 로그인 Route Handler를 부른다. 로그인하면 원래 경로로 돌려보낸다.
    const signIn = request.nextUrl.clone();
    signIn.pathname = "/admin/api/session";
    signIn.search = new URLSearchParams({ next: pathname + request.nextUrl.search }).toString();
    return NextResponse.rewrite(signIn);
  }
  return NextResponse.next();
}

export const config = {
  matcher: ["/admin", "/admin/:path*"],
};
