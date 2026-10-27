"use server";

import { refresh } from "next/cache";
import { AdminApiError, adminFetch } from "../api/admin-fetch";

// 유저 조치 Server Action(spec US4). Next가 Origin을 확인하고(ADMIN_ALLOWED_ORIGIN), 서버가 감사 로그를 남긴다.
export type ActionState = { status: "idle" | "done" | "error"; message?: string };

function failure(error: unknown): ActionState {
  if (error instanceof AdminApiError) return { status: "error", message: error.message };
  throw error;
}

export async function revokeSessionsAction(
  _prev: ActionState,
  form: FormData,
): Promise<ActionState> {
  const userId = String(form.get("userId") ?? "");
  try {
    const result = await adminFetch<{ revokedCount: number }>(
      `/users/${encodeURIComponent(userId)}:revoke-sessions`,
      { method: "POST", body: JSON.stringify({ reason: String(form.get("reason") ?? "") }) },
    );
    refresh();
    return { status: "done", message: `세션 ${result.revokedCount}개를 끊었어요.` };
  } catch (error) {
    return failure(error);
  }
}

export async function requestDeletionAction(
  _prev: ActionState,
  form: FormData,
): Promise<ActionState> {
  const userId = String(form.get("userId") ?? "");
  try {
    await adminFetch(`/users/${encodeURIComponent(userId)}:request-deletion`, {
      method: "POST",
      body: JSON.stringify({
        reason: String(form.get("reason") ?? ""),
        confirmNickname: String(form.get("confirmNickname") ?? ""),
      }),
    });
    refresh();
    return { status: "done", message: "탈퇴 대기로 바꿨어요." };
  } catch (error) {
    return failure(error);
  }
}
