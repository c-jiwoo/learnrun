import { NextResponse, type NextRequest } from "next/server";
import { clearAdminToken } from "@/features/admin/session";

// 서버가 운영자 토큰을 거절했을 때 adminFetch가 보내는 곳. Server Component에서는 쿠키를 지울 수 없어 여기서 지운다.
// 다른 사이트가 링크로 로그아웃시키지 못하게 같은 사이트에서 온 이동만 받는다(Sec-Fetch-Site가 없는 오래된 브라우저는 통과).
export async function GET(request: NextRequest) {
  const site = request.headers.get("sec-fetch-site");
  if (site && site !== "same-origin" && site !== "none") {
    return new NextResponse(null, { status: 403 });
  }
  await clearAdminToken();
  return new NextResponse(null, { status: 307, headers: { Location: "/admin/login?expired=1" } });
}
