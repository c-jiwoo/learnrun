import { kstLocalToMs, msToKstLocal } from "../observability/logs-query.ts";

// QA용 러닝 기록 넣기(S15P31E104-623). 범위는 서버(AdminQaRunService)와 같다. 서버가 다시 확인한다.
export const INJECT_LIMITS = {
  minDistanceKm: 0.1,
  maxDistanceKm: 42.195,
  minMinutes: 1,
  maxMinutes: 360,
  maxCount: 20,
  maxIntervalDays: 14,
  minPaceSecPerKm: 150,
  maxPaceSecPerKm: 1200,
} as const;

export type InjectRunsBody = {
  latestStartedAt: string;
  distanceKm: number;
  durationMinutes: number;
  count: number;
  intervalDays: number;
  aiFeedback: boolean;
  reason: string;
  completeFirstAssessmentIfMissing: boolean;
};

/** 기록을 넣기 전에 마친 첫 측정(S15P31E104-632). 이미 스테이지가 있었으면 null이다. */
export type FirstAssessment = {
  runId: string;
  measuredAt: string;
  axis: "DURATION" | "DISTANCE";
  journeyKind: "EXTEND" | "REDUCE";
  firstStageGoal: { durationMs?: number; distanceMeters?: number; targetTimeMs?: number };
  journeyGoal: { durationMs?: number; distanceMeters?: number; targetTimeMs?: number };
  maxStageNumber: number;
};

export type InjectRunsResult = {
  runIds: string[];
  milestoneKeys: string[];
  firstAssessment: FirstAssessment | null;
};

/** 다이얼로그를 열 때 채우는 시작 시각. 지금보다 3시간 전(한국 시간)이다. */
export function defaultStartLocal(nowMs: number): string {
  return msToKstLocal(nowMs - 3 * 60 * 60 * 1000);
}

/** 폼 값을 요청 본문으로 바꾼다. 틀린 값이 있으면 이유를 돌려준다. */
export function parseInjectRuns(
  values: Record<string, string>,
  nowMs: number,
): { body: InjectRunsBody } | { error: string } {
  const startMs = kstLocalToMs(values.latestStartedAt);
  if (startMs === undefined) return { error: "시작 시각을 골라 주세요." };
  const distanceKm = Number(values.distanceKm);
  const durationMinutes = Number(values.durationMinutes);
  const count = Number(values.count);
  const intervalDays = Number(values.intervalDays);
  const l = INJECT_LIMITS;
  if (!(distanceKm >= l.minDistanceKm && distanceKm <= l.maxDistanceKm)) {
    return { error: `거리는 ${l.minDistanceKm}~${l.maxDistanceKm}km로 적어 주세요.` };
  }
  if (
    !Number.isInteger(durationMinutes) ||
    durationMinutes < l.minMinutes ||
    durationMinutes > l.maxMinutes
  ) {
    return { error: `시간은 ${l.minMinutes}~${l.maxMinutes}분으로 적어 주세요.` };
  }
  const pace = (durationMinutes * 60) / distanceKm;
  if (pace < l.minPaceSecPerKm || pace > l.maxPaceSecPerKm) {
    return { error: "페이스가 1km 2분 30초~20분 안에 들도록 거리와 시간을 맞춰 주세요." };
  }
  if (!Number.isInteger(count) || count < 1 || count > l.maxCount) {
    return { error: `개수는 1~${l.maxCount}개로 적어 주세요.` };
  }
  if (!Number.isInteger(intervalDays) || intervalDays < 1 || intervalDays > l.maxIntervalDays) {
    return { error: `간격은 1~${l.maxIntervalDays}일로 적어 주세요.` };
  }
  if (startMs + durationMinutes * 60 * 1000 > nowMs) {
    return { error: "지금보다 먼저 끝나는 시작 시각을 골라 주세요." };
  }
  return {
    body: {
      latestStartedAt: new Date(startMs).toISOString(),
      distanceKm,
      durationMinutes,
      count,
      intervalDays,
      aiFeedback: values.aiFeedback === "true",
      reason: values.reason ?? "",
      // 값이 없으면 서버 기본값(true)과 같게 첫 측정을 마친다.
      completeFirstAssessmentIfMissing: values.completeFirstAssessmentIfMissing !== "false",
    },
  };
}

/** 1km 페이스를 `5분 30초`로. 계산할 수 없으면 null이다. */
export function formatPace(distanceKm: number, durationMinutes: number): string | null {
  if (!(distanceKm > 0) || !(durationMinutes > 0)) return null;
  const seconds = Math.round((durationMinutes * 60) / distanceKm);
  return `${Math.floor(seconds / 60)}분 ${seconds % 60}초`;
}

function goalText(goal: FirstAssessment["firstStageGoal"]): string {
  const minutes = (ms: number) => {
    const total = Math.round(ms / 1000);
    const m = Math.floor(total / 60);
    const sec = total % 60;
    return sec === 0 ? `${m}분` : `${m}분 ${sec}초`;
  };
  const km = (meters: number) => `${Number((meters / 1000).toFixed(2))}km`;
  if (goal.targetTimeMs !== undefined && goal.distanceMeters !== undefined) {
    return `${km(goal.distanceMeters)} ${minutes(goal.targetTimeMs)}`;
  }
  if (goal.durationMs !== undefined && goal.distanceMeters !== undefined) {
    return `${minutes(goal.durationMs)} 동안 ${km(goal.distanceMeters)}`;
  }
  if (goal.durationMs !== undefined) return minutes(goal.durationMs);
  if (goal.distanceMeters !== undefined) return km(goal.distanceMeters);
  return "";
}

/** 첫 측정 완료(S15P31E104-684) 결과 안내 문구. */
export function firstAssessmentMessage(first: FirstAssessment): string {
  const kind = first.journeyKind === "EXTEND" ? "늘리기" : "줄이기";
  return (
    `실력 측정을 마치고 ${kind} 여정(1단계 ${goalText(first.firstStageGoal)}, ` +
    `여정 목표 ${goalText(first.journeyGoal)}, ${first.maxStageNumber}단계)을 만들었어요. ` +
    "앱에서 로그아웃한 뒤 다시 로그인하면 스테이지 홈이 보여요."
  );
}

/** 넣기 결과 안내 문구. */
export function injectRunsMessage(result: InjectRunsResult): string {
  const milestones =
    result.milestoneKeys.length > 0
      ? ` 거리 이정표 ${result.milestoneKeys.length}개도 만들었어요.`
      : "";
  const first = result.firstAssessment;
  if (first === null) {
    return `러닝 기록 ${result.runIds.length}개를 넣었어요.${milestones} 앱에서 기록 탭을 새로고침하거나 다시 열면 보여요.`;
  }
  const kind = first.journeyKind === "EXTEND" ? "늘리기" : "줄이기";
  return (
    `실력 측정을 마치고 ${kind} 여정(1단계 ${goalText(first.firstStageGoal)}, ` +
    `여정 목표 ${goalText(first.journeyGoal)}, ${first.maxStageNumber}단계)을 만든 뒤 ` +
    `러닝 기록 ${result.runIds.length}개를 넣었어요.${milestones} ` +
    "앱에서 로그아웃한 뒤 다시 로그인하면 스테이지 홈과 기록이 보여요."
  );
}
