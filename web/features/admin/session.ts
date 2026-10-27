import "server-only";
import { cookies } from "next/headers";
import { ADMIN_SESSION_COOKIE } from "./session-cookie";

// 운영자 JWT는 httpOnly 쿠키에만 둔다. 브라우저 JS는 읽지 못한다(016 research R3).
const MAX_AGE_SECONDS = 8 * 60 * 60;

export async function readAdminToken(): Promise<string | undefined> {
  return (await cookies()).get(ADMIN_SESSION_COOKIE)?.value;
}

/** Route Handler·Server Action에서만 부른다. */
export async function writeAdminToken(token: string) {
  (await cookies()).set(ADMIN_SESSION_COOKIE, token, {
    httpOnly: true,
    secure: true,
    sameSite: "strict",
    path: "/admin",
    maxAge: MAX_AGE_SECONDS,
  });
}

/** Route Handler·Server Action에서만 부른다. */
export async function clearAdminToken() {
  (await cookies()).delete({ name: ADMIN_SESSION_COOKIE, path: "/admin" });
}
