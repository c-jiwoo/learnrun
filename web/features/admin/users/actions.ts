"use server";

import { refresh } from "next/cache";
import { AdminApiError, adminFetch } from "../api/admin-fetch";
import { parseInjectRuns } from "./inject-runs";

// 유저 조치 Server Action(spec US4, 019 US8). Next가 Origin을 확인하고(ADMIN_ALLOWED_ORIGIN), 서버가 감사 로그를 남긴다.
// notice는 요청은 성공했지만 알림이 나가지 않은 경우(기기 없음·수신 꺼짐 등)다.
export type ActionState = { status: "idle" | "done" | "notice" | "error"; message?: string };

// contracts/openapi.yaml WeeklyReportPushResult·TestPushResult.
type PushResult =
  "SENT" | "NO_DEVICE" | "RECEIVE_OFF" | "NO_RUNS" | "NO_CONSENT" | "NOT_ACTIVE" | "PUSH_DISABLED";

export type TestPushType = "WEEKLY_REPORT_READY";

const NOT_SENT: Record<Exclude<PushResult, "SENT">, string> = {
  NO_DEVICE: "등록된 기기가 없어 보내지 못했어요.",
  RECEIVE_OFF: "유저가 이 알림을 꺼 둬서 보내지 않았어요.",
  NO_RUNS: "지난주에 리포트에 들어갈 러닝이 없어 리포트를 만들지 않았어요.",
  NO_CONSENT: "AI 피드백 동의가 없어 리포트를 만들지 않았어요.",
  NOT_ACTIVE: "정상 계정이 아니라 보내지 않았어요.",
  PUSH_DISABLED: "서버 푸시가 꺼져 있어 기기로 보내지 않고 서버 로그에만 남겼어요.",
};

function pushState(result: PushResult, sent: string): ActionState {
  return result === "SENT"
    ? { status: "done", message: sent }
    : { status: "notice", message: NOT_SENT[result] };
}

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

export async function sendWeeklyReportAction(
  _prev: ActionState,
  form: FormData,
): Promise<ActionState> {
  const userId = String(form.get("userId") ?? "");
  try {
    const result = await adminFetch<{ result: PushResult; weekStart: string | null }>(
      `/users/${encodeURIComponent(userId)}:send-weekly-report`,
      { method: "POST", body: JSON.stringify({ reason: String(form.get("reason") ?? "") }) },
    );
    refresh();
    const state = pushState(result.result, "지난주 주간 리포트 알림을 보냈어요.");
    const week = result.weekStart ? `(${result.weekStart} 주) ` : "";
    return { ...state, message: `${week}${state.message}` };
  } catch (error) {
    return failure(error);
  }
}

export async function sendTestPushAction(_prev: ActionState, form: FormData): Promise<ActionState> {
  const userId = String(form.get("userId") ?? "");
  try {
    const result = await adminFetch<{ result: PushResult }>(
      `/users/${encodeURIComponent(userId)}:send-test-push`,
      {
        method: "POST",
        body: JSON.stringify({
          type: String(form.get("type") ?? "") as TestPushType,
          reason: String(form.get("reason") ?? ""),
        }),
      },
    );
    refresh();
    return pushState(result.result, "테스트 알림을 보냈어요.");
  } catch (error) {
    return failure(error);
  }
}

// QA용 러닝 기록 넣기(S15P31E104-623). 앱 run 업로드와 같은 서버 경로로 저장되고, 앱은 다음 동기화 때 내려받는다.
export async function injectRunsAction(_prev: ActionState, form: FormData): Promise<ActionState> {
  const userId = String(form.get("userId") ?? "");
  const values = Object.fromEntries(
    [
      "latestStartedAt",
      "distanceKm",
      "durationMinutes",
      "count",
      "intervalDays",
      "aiFeedback",
      "reason",
    ].map((key) => [key, String(form.get(key) ?? "")]),
  );
  const parsed = parseInjectRuns(values, Date.now());
  if ("error" in parsed) return { status: "error", message: parsed.error };
  try {
    const result = await adminFetch<{ runIds: string[]; milestoneKeys: string[] }>(
      `/users/${encodeURIComponent(userId)}:inject-runs`,
      { method: "POST", body: JSON.stringify(parsed.body) },
    );
    refresh();
    const milestones =
      result.milestoneKeys.length > 0
        ? ` 거리 이정표 ${result.milestoneKeys.length}개도 만들었어요.`
        : "";
    return {
      status: "done",
      message: `러닝 기록 ${result.runIds.length}개를 넣었어요.${milestones} 앱에서 기록 탭을 새로고침하거나 다시 열면 보여요.`,
    };
  } catch (error) {
    return failure(error);
  }
}
