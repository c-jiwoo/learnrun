// 어드민 로그 화면의 입력 검사·LogQL 조립·Loki 응답 변환(016 research R13, contracts/observability.md).
// 운영자는 조회문을 직접 쓰지 못한다. 허용 목록 값과 형식 검사를 통과한 값만 정해진 틀에 escape해서 넣는다.
// 외부 패키지를 import하지 않는 순수 함수만 둔다(node:test로 바로 돈다. 상대 import는 .ts 확장자를 붙인다).
import { redactForDisplay } from "./redact.ts";

export const LOG_SERVICES = ["server", "server-candidate"] as const;
export const LOG_LEVELS = ["ERROR", "WARN", "INFO", "DEBUG", "TRACE"] as const;
export const LOG_RANGES = ["15m", "1h", "6h", "24h", "custom"] as const;
export const LOG_PAGE_SIZE = 100;
/** Loki retention_period·max_query_lookback(336h)와 같다. */
export const LOG_RETENTION_MS = 14 * 24 * 60 * 60 * 1000;
export const LOG_SEARCH_MAX = 200;

export type LogService = (typeof LOG_SERVICES)[number];
export type LogLevel = (typeof LOG_LEVELS)[number];
export type LogRange = (typeof LOG_RANGES)[number];

const RANGE_MS: Record<Exclude<LogRange, "custom">, number> = {
  "15m": 15 * 60 * 1000,
  "1h": 60 * 60 * 1000,
  "6h": 6 * 60 * 60 * 1000,
  "24h": 24 * 60 * 60 * 1000,
};

/** 서버 TraceIdFilter가 받는 X-Request-Id 형식과 같다. */
const REQUEST_ID = /^[A-Za-z0-9._-]{1,64}$/;
/** UserLogContextFilter의 HMAC 앞 16자(hex). */
const USER_HASH = /^[0-9a-f]{16}$/;
const USER_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const CONTROL = /[\u0000-\u001f\u007f]/;
const NANOS = /^\d{1,20}$/;
const KST_LOCAL = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})$/;
const KST_OFFSET_MS = 9 * 60 * 60 * 1000;

type SearchParams = Record<string, string | string[] | undefined>;

export function isUserId(value: string | undefined): value is string {
  return value !== undefined && USER_ID.test(value);
}

/** URL query를 정리한 값. 폼 기본값으로도 쓴다. 형식 검사는 planLogQuery가 한다. */
export type LogFilters = {
  service: LogService;
  level?: LogLevel;
  requestId?: string;
  userHash?: string;
  /** 유저 ID(UUID). 화면이 유저 상세 API로 userHash를 받아 바꿔 넣는다. 조회문에는 들어가지 않는다. */
  userId?: string;
  q?: string;
  range: LogRange;
  from?: string;
  to?: string;
  before?: string;
};

export type LogFilterField = "requestId" | "userHash" | "userId" | "q" | "range";

export type LogQueryPlan =
  | { ok: true; query: string; startNs: string; endNs: string; limit: number }
  | { ok: false; errors: Partial<Record<LogFilterField, string>> };

const first = (value: string | string[] | undefined) =>
  (Array.isArray(value) ? value[0] : value)?.trim() || undefined;

function pick<T extends string>(allowed: readonly T[], value: string | undefined): T | undefined {
  return allowed.find((candidate) => candidate === value);
}

export function parseLogFilters(params: SearchParams): LogFilters {
  return {
    service: pick(LOG_SERVICES, first(params.service)) ?? "server",
    level: pick(LOG_LEVELS, first(params.level)),
    requestId: first(params.requestId),
    userHash: first(params.userHash),
    userId: first(params.userId),
    q: first(params.q),
    range: pick(LOG_RANGES, first(params.range)) ?? "1h",
    from: first(params.from),
    to: first(params.to),
    before: first(params.before),
  };
}

/** LogQL 큰따옴표 문자열 안에 넣을 수 있게 역슬래시와 큰따옴표를 escape한다. */
export function escapeLogQlString(value: string): string {
  return value.replace(/[\\"]/g, (char) => `\\${char}`);
}

/** RE2 정규식 메타 문자를 escape한다. */
export function escapeRegex(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, (char) => `\\${char}`);
}

/** 검사를 통과한 filters로 조회문을 만든다. */
export function buildLogQl(filters: LogFilters): string {
  const selector = [`service="${filters.service}"`];
  if (filters.level) selector.push(`level="${filters.level}"`);
  let query = `{${selector.join(", ")}}`;
  const labels: string[] = [];
  if (filters.requestId) labels.push(`requestId="${escapeLogQlString(filters.requestId)}"`);
  if (filters.userHash) labels.push(`userHash="${escapeLogQlString(filters.userHash)}"`);
  if (labels.length > 0) query += ` | json | ${labels.join(" | ")}`;
  if (filters.q) query += ` |~ "${escapeLogQlString(`(?i)${escapeRegex(filters.q)}`)}"`;
  return query;
}

/** `YYYY-MM-DDTHH:mm`(datetime-local, 한국 시간)을 epoch ms로. */
export function kstLocalToMs(value: string | undefined): number | undefined {
  const match = value ? KST_LOCAL.exec(value) : null;
  if (!match) return undefined;
  const [year, month, day, hour, minute] = match.slice(1).map(Number);
  if (month < 1 || month > 12 || day < 1 || day > 31 || hour > 23 || minute > 59) return undefined;
  const utc = Date.UTC(year, month - 1, day, hour, minute);
  if (new Date(utc).getUTCDate() !== day) return undefined;
  return utc - KST_OFFSET_MS;
}

/** epoch ms를 datetime-local 값(한국 시간)으로. */
export function msToKstLocal(ms: number): string {
  return new Date(ms + KST_OFFSET_MS).toISOString().slice(0, 16);
}

const toNanos = (ms: number) => (BigInt(Math.trunc(ms)) * BigInt(1_000_000)).toString();

/** 입력을 검사하고 Loki query_range 인자를 만든다. 하나라도 틀리면 조회하지 않는다. */
export function planLogQuery(filters: LogFilters, nowMs: number): LogQueryPlan {
  const errors: Partial<Record<LogFilterField, string>> = {};
  if (filters.requestId && !REQUEST_ID.test(filters.requestId)) {
    errors.requestId = "추적 ID는 영문·숫자·. _ - 64자 이하예요.";
  }
  if (filters.userHash && !USER_HASH.test(filters.userHash)) {
    errors.userHash = "유저 해시는 소문자 hex 16자예요.";
  }
  if (filters.userId && !USER_ID.test(filters.userId)) {
    errors.userId = "유저 ID는 UUID 형식이에요.";
  }
  if (filters.q && (filters.q.length > LOG_SEARCH_MAX || CONTROL.test(filters.q))) {
    errors.q = `검색어는 줄바꿈 없이 ${LOG_SEARCH_MAX}자 이하로 적어 주세요.`;
  }

  let startMs: number;
  let endMs = nowMs;
  if (filters.range === "custom") {
    const from = kstLocalToMs(filters.from);
    const to = kstLocalToMs(filters.to);
    if (from === undefined || to === undefined) {
      errors.range = "시작과 끝을 모두 골라 주세요.";
      startMs = nowMs;
    } else if (from >= to) {
      errors.range = "시작이 끝보다 앞서야 해요.";
      startMs = from;
    } else if (from >= nowMs) {
      errors.range = "시작은 지금보다 앞이어야 해요.";
      startMs = from;
    } else if (from < nowMs - LOG_RETENTION_MS) {
      errors.range = "로그는 14일 동안만 보관해요. 시작을 14일 안으로 골라 주세요.";
      startMs = from;
    } else {
      startMs = from;
      endMs = Math.min(to, nowMs);
    }
  } else {
    startMs = nowMs - RANGE_MS[filters.range];
  }

  if (Object.keys(errors).length > 0) return { ok: false, errors };

  const startNs = toNanos(startMs);
  let endNs = toNanos(endMs);
  if (filters.before && NANOS.test(filters.before)) {
    const before = BigInt(filters.before);
    if (before > BigInt(startNs) && before < BigInt(endNs)) endNs = before.toString();
  }
  return { ok: true, query: buildLogQl(filters), startNs, endNs, limit: LOG_PAGE_SIZE };
}

export type LogEntry = {
  /** 같은 나노초 줄도 겹치지 않게 순번을 붙인다. */
  id: string;
  ns: string;
  /** ISO 시각. 화면이 한국 시간으로 바꾼다. */
  time: string;
  level: string | undefined;
  logger: string | undefined;
  message: string;
  requestId: string | undefined;
  userHash: string | undefined;
  /** 펼쳤을 때 보이는 원문. JSON이면 들여쓰기한 JSON. */
  detail: string;
};

const text = (value: unknown) => (typeof value === "string" ? value : undefined);

function toEntry(nsValue: string, line: string, streamLevel: string | undefined, index: number) {
  let parsed: Record<string, unknown> | undefined;
  if (line.startsWith("{")) {
    try {
      const value: unknown = JSON.parse(line);
      if (value && typeof value === "object" && !Array.isArray(value)) {
        parsed = value as Record<string, unknown>;
      }
    } catch {
      parsed = undefined;
    }
  }
  const ms = Number(BigInt(nsValue) / BigInt(1_000_000));
  const entry: LogEntry = {
    id: `${nsValue}-${index}`,
    ns: nsValue,
    time: new Date(ms).toISOString(),
    level: text(parsed?.level) ?? streamLevel,
    logger: text(parsed?.logger_name),
    message: redactForDisplay(parsed ? (text(parsed.message) ?? line) : line),
    requestId: text(parsed?.requestId),
    userHash: text(parsed?.userHash),
    detail: redactForDisplay(parsed ? JSON.stringify(parsed, null, 2) : line),
  };
  return entry;
}

/** Loki streams 응답을 한 목록으로 합쳐 최신순으로 정렬한다. 모양이 다르면 빈 목록이다. */
export function parseLokiStreams(body: unknown): LogEntry[] {
  const result = (body as { data?: { result?: unknown } } | null)?.data?.result;
  if (!Array.isArray(result)) return [];
  const rows: { ns: string; line: string; level: string | undefined }[] = [];
  for (const stream of result) {
    const values = (stream as { values?: unknown })?.values;
    if (!Array.isArray(values)) continue;
    const level = text((stream as { stream?: Record<string, unknown> }).stream?.level);
    for (const value of values) {
      if (!Array.isArray(value)) continue;
      const [nsValue, line] = value;
      if (typeof nsValue !== "string" || !NANOS.test(nsValue) || typeof line !== "string") continue;
      rows.push({ ns: nsValue, line, level });
    }
  }
  rows.sort((a, b) => {
    const left = BigInt(a.ns);
    const right = BigInt(b.ns);
    return left === right ? 0 : left > right ? -1 : 1;
  });
  return rows.map((row, index) => toEntry(row.ns, row.line, row.level, index));
}
