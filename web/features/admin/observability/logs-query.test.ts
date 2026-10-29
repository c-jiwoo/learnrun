import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  buildLogQl,
  escapeLogQlString,
  isUserId,
  kstLocalToMs,
  parseLogFilters,
  parseLokiStreams,
  planLogQuery,
} from "./logs-query.ts";
import { redactForDisplay } from "./redact.ts";

const NOW = Date.UTC(2026, 9, 28, 3, 0, 0); // 2026-10-28 12:00 KST
const ns = (ms: number) => (BigInt(ms) * BigInt(1_000_000)).toString();

describe("parseLogFilters", () => {
  it("빈 입력이면 server, 1시간", () => {
    const filters = parseLogFilters({});
    assert.equal(filters.service, "server");
    assert.equal(filters.range, "1h");
    assert.equal(filters.level, undefined);
  });

  it("허용 목록 밖 서비스·수준·기간은 기본값으로", () => {
    const filters = parseLogFilters({ service: 'server"}', level: "FATAL", range: "99d" });
    assert.equal(filters.service, "server");
    assert.equal(filters.level, undefined);
    assert.equal(filters.range, "1h");
  });

  it("배열 값은 첫 값, 앞뒤 공백은 지운다", () => {
    const filters = parseLogFilters({ level: ["WARN", "ERROR"], requestId: "  abc  " });
    assert.equal(filters.level, "WARN");
    assert.equal(filters.requestId, "abc");
  });
});

describe("userId", () => {
  it("URL query에서 읽고 조회문에는 넣지 않는다", () => {
    const filters = parseLogFilters({ userId: " 7f1c2a9e-0000-4000-8000-000000000001 " });
    assert.equal(filters.userId, "7f1c2a9e-0000-4000-8000-000000000001");
    assert.equal(buildLogQl(filters), '{service="server"}');
  });

  it("UUID가 아니면 조회하지 않고 형식 안내", () => {
    const plan = planLogQuery(parseLogFilters({ userId: 'x"} | json' }), NOW);
    assert.equal(plan.ok, false);
    if (!plan.ok) assert.equal(plan.errors.userId, "유저 ID는 UUID 형식이에요.");
  });

  it("isUserId는 UUID만 받는다", () => {
    assert.equal(isUserId("7F1C2A9E-0000-4000-8000-000000000001"), true);
    assert.equal(isUserId("0123456789abcdef"), false);
    assert.equal(isUserId(undefined), false);
  });
});

describe("escapeLogQlString", () => {
  it("역슬래시와 큰따옴표를 escape한다", () => {
    assert.equal(escapeLogQlString('a"b\\c'), 'a\\"b\\\\c');
  });
});

describe("buildLogQl", () => {
  it("기본은 server stream만", () => {
    assert.equal(buildLogQl(parseLogFilters({})), '{service="server"}');
  });

  it("수준은 stream selector label", () => {
    assert.equal(
      buildLogQl(parseLogFilters({ service: "server-candidate", level: "ERROR" })),
      '{service="server-candidate", level="ERROR"}',
    );
  });

  it("requestId·userHash는 json 한 번 뒤 label filter", () => {
    const query = buildLogQl(
      parseLogFilters({ requestId: "req-1.A_b", userHash: "0123456789abcdef" }),
    );
    assert.equal(
      query,
      '{service="server"} | json | requestId="req-1.A_b" | userHash="0123456789abcdef"',
    );
  });

  it("검색어는 대소문자 무시 정규식, 메타 문자와 따옴표가 문자열 밖으로 나가지 않는다", () => {
    const query = buildLogQl(parseLogFilters({ q: 'a.b"} | line_format "x\\`(' }));
    assert.equal(
      query,
      '{service="server"} |~ "(?i)a\\\\.b\\"\\\\} \\\\| line_format \\"x\\\\\\\\`\\\\("',
    );
    // 문자열 리터럴은 하나뿐이고 끝까지 닫혀 있어야 한다.
    const literal = query.slice(query.indexOf('|~ "') + 4);
    assert.ok(literal.endsWith('"'));
    const body = literal.slice(0, -1);
    assert.ok(!/(^|[^\\])(\\\\)*"/.test(body), "escape되지 않은 따옴표가 없다");
  });
});

describe("planLogQuery", () => {
  it("기본 1시간, 100줄, 나노초", () => {
    const plan = planLogQuery(parseLogFilters({}), NOW);
    assert.ok(plan.ok);
    assert.equal(plan.endNs, ns(NOW));
    assert.equal(plan.startNs, ns(NOW - 3_600_000));
    assert.equal(plan.limit, 100);
  });

  it("형식이 틀린 requestId·userHash는 조회하지 않는다", () => {
    const plan = planLogQuery(parseLogFilters({ requestId: "a b", userHash: "XYZ" }), NOW);
    assert.equal(plan.ok, false);
    if (plan.ok) return;
    assert.ok(plan.errors.requestId);
    assert.ok(plan.errors.userHash);
  });

  it("requestId 64자는 되고 65자는 안 된다", () => {
    assert.ok(planLogQuery(parseLogFilters({ requestId: "a".repeat(64) }), NOW).ok);
    assert.equal(planLogQuery(parseLogFilters({ requestId: "a".repeat(65) }), NOW).ok, false);
  });

  it("검색어 200자 초과·제어 문자는 거절", () => {
    assert.ok(planLogQuery(parseLogFilters({ q: "가".repeat(200) }), NOW).ok);
    assert.equal(planLogQuery(parseLogFilters({ q: "가".repeat(201) }), NOW).ok, false);
    assert.equal(planLogQuery(parseLogFilters({ q: "a\nb" }), NOW).ok, false);
  });

  it("사용자 지정은 KST로 읽는다", () => {
    const plan = planLogQuery(
      parseLogFilters({ range: "custom", from: "2026-10-28T09:00", to: "2026-10-28T10:30" }),
      NOW,
    );
    assert.ok(plan.ok);
    assert.equal(plan.startNs, ns(Date.UTC(2026, 9, 28, 0, 0)));
    assert.equal(plan.endNs, ns(Date.UTC(2026, 9, 28, 1, 30)));
  });

  it("사용자 지정 시작이 14일보다 앞서거나 끝보다 늦으면 거절", () => {
    const old = planLogQuery(
      parseLogFilters({ range: "custom", from: "2026-10-13T11:00", to: "2026-10-28T10:00" }),
      NOW,
    );
    assert.equal(old.ok, false);
    const reversed = planLogQuery(
      parseLogFilters({ range: "custom", from: "2026-10-28T10:00", to: "2026-10-28T09:00" }),
      NOW,
    );
    assert.equal(reversed.ok, false);
    const missing = planLogQuery(parseLogFilters({ range: "custom", from: "x" }), NOW);
    assert.equal(missing.ok, false);
  });

  it("사용자 지정 시작이 지금보다 뒤면 거절", () => {
    const future = planLogQuery(
      parseLogFilters({ range: "custom", from: "2026-10-29T00:00", to: "2026-10-29T01:00" }),
      NOW,
    );
    assert.equal(future.ok, false);
    if (!future.ok) assert.equal(future.errors.range, "시작은 지금보다 앞이어야 해요.");
  });

  it("사용자 지정 끝이 미래면 지금까지", () => {
    const plan = planLogQuery(
      parseLogFilters({ range: "custom", from: "2026-10-28T11:00", to: "2026-10-29T00:00" }),
      NOW,
    );
    assert.ok(plan.ok);
    assert.equal(plan.endNs, ns(NOW));
  });

  it("before가 기간 안이면 end를 그 값으로, 숫자가 아니면 무시", () => {
    const before = ns(NOW - 60_000);
    const plan = planLogQuery(parseLogFilters({ before }), NOW);
    assert.ok(plan.ok);
    assert.equal(plan.endNs, before);
    const bad = planLogQuery(parseLogFilters({ before: "1e9" }), NOW);
    assert.ok(bad.ok);
    assert.equal(bad.endNs, ns(NOW));
  });
});

describe("kstLocalToMs", () => {
  it("형식이 아니면 undefined", () => {
    assert.equal(kstLocalToMs("2026-10-28"), undefined);
    assert.equal(kstLocalToMs("2026-13-01T00:00"), undefined);
    assert.equal(kstLocalToMs("2026-10-28T00:00"), Date.UTC(2026, 9, 27, 15, 0));
  });
});

describe("parseLokiStreams", () => {
  const json = JSON.stringify({
    "@timestamp": "2026-10-28T02:59:00.123Z",
    level: "ERROR",
    logger_name: "com.learnrun.Api",
    message: "boom",
    requestId: "r1",
    userHash: "0123456789abcdef",
  });
  const body = {
    status: "success",
    data: {
      resultType: "streams",
      result: [
        { stream: { level: "ERROR" }, values: [["1761620340123000000", json]] },
        {
          stream: { level: "INFO" },
          values: [
            ["1761620350000000000", "plain line Bearer abc.def"],
            ["1761620330000000000", "{not json"],
          ],
        },
      ],
    },
  };

  it("모든 stream을 합쳐 최신순으로 정렬한다", () => {
    const entries = parseLokiStreams(body);
    assert.deepEqual(
      entries.map((entry) => entry.ns),
      ["1761620350000000000", "1761620340123000000", "1761620330000000000"],
    );
  });

  it("JSON 줄은 필드를 읽고 평문은 줄 전체가 메시지", () => {
    const [plain, structured, broken] = parseLokiStreams(body);
    assert.equal(structured.level, "ERROR");
    assert.equal(structured.logger, "com.learnrun.Api");
    assert.equal(structured.message, "boom");
    assert.equal(structured.requestId, "r1");
    assert.equal(structured.userHash, "0123456789abcdef");
    assert.ok(structured.detail.includes('"logger_name": "com.learnrun.Api"'));
    assert.equal(plain.level, "INFO");
    assert.equal(plain.message, "plain line [REDACTED]");
    assert.equal(broken.message, "{not json");
    assert.equal(plain.time, new Date(1761620350000).toISOString());
  });

  it("모양이 다르면 빈 목록", () => {
    assert.deepEqual(parseLokiStreams({ status: "success", data: { result: "x" } }), []);
    assert.deepEqual(parseLokiStreams(null), []);
  });
});

describe("redactForDisplay", () => {
  it("JWT와 Bearer 값을 가린다", () => {
    assert.equal(
      redactForDisplay("token eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.sig_-1 end"),
      "token [REDACTED] end",
    );
    assert.equal(
      redactForDisplay("Authorization: bearer abc.DEF-123"),
      "Authorization: [REDACTED]",
    );
    assert.equal(redactForDisplay("nothing here"), "nothing here");
  });
});
