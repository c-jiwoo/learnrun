import { NextResponse } from "next/server";
import { clearAdminToken } from "@/features/admin/session";

// 서버가 운영자 토큰을 거절했을 때 adminFetch가 보내는 곳. Server Component에서는 쿠키를 지울 수 없어 여기서 지운다.
export async function GET() {
  await clearAdminToken();
  return new NextResponse(null, { status: 307, headers: { Location: "/admin/login?expired=1" } });
}
