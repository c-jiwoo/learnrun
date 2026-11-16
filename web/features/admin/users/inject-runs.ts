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
    },
  };
}

/** 1km 페이스를 `5분 30초`로. 계산할 수 없으면 null이다. */
export function formatPace(distanceKm: number, durationMinutes: number): string | null {
  if (!(distanceKm > 0) || !(durationMinutes > 0)) return null;
  const seconds = Math.round((durationMinutes * 60) / distanceKm);
  return `${Math.floor(seconds / 60)}분 ${seconds % 60}초`;
}
