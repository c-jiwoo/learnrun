# 어드민 웹 → Loki·Prometheus 조회 계약

016 US2 변경(2026-10-28, research R13)으로 어드민 웹 서버가 관측 저장소를 직접 읽는다. 서버(`/api/v1/admin/**`) 계약은 [openapi.yaml](openapi.yaml)이고 바뀌지 않는다. 이 문서는 어드민 웹 서버가 보내는 조회와 받는 응답만 정한다. 브라우저는 이 조회를 보내지 않는다.

## 공통

| 항목 | 값 |
| --- | --- |
| 호출하는 곳 | 어드민 웹 Next 서버(`web/features/admin/observability/*-client.ts`, `server-only`) |
| 주소 | env `LOKI_URL`(기본 `http://loki:3100`), `PROMETHEUS_URL`(기본 `http://prometheus:9090`). 관측 compose 네트워크 안 주소이고 publish하지 않는다 |
| 메서드 | GET만. 저장소를 바꾸는 API(Loki push·delete, Prometheus admin)는 부르지 않는다 |
| timeout | 요청마다 10초 |
| 앞선 확인 | 조회 전에 운영자 API `GET /api/v1/admin/me`가 200이어야 한다. 401이면 조회하지 않고 다시 들어가기로 보낸다 |
| 실패 | 연결 실패·timeout·5xx·`status != "success"`는 "연결할 수 없어요"(화면) / 패널 하나 실패는 그 패널만 "불러오지 못했어요" |

## 로그(Loki)

`GET /loki/api/v1/query_range?query=<LogQL>&start=<ns>&end=<ns>&limit=100&direction=backward`

조회문은 아래 틀로만 만든다. `< >`는 검사를 통과한 값이다.

```logql
{service="<service>"[, level="<level>"]} [| json | requestId="<requestId>"] [| userHash="<userHash>"] [|~ "<search>"]
```

| 입력(URL query) | 받는 값 | 조회문 |
| --- | --- | --- |
| `service` | `server`(기본)·`server-candidate` | stream selector |
| `level` | 없음(전체)·`ERROR`·`WARN`·`INFO`·`DEBUG`·`TRACE` | stream selector label |
| `requestId` | `[A-Za-z0-9._-]{1,64}` | `| json | requestId="…"` |
| `userHash` | `[0-9a-f]{16}` | `| json | userHash="…"`(requestId와 같이 오면 `| json` 한 번) |
| `q` | 1~200자, 제어 문자 없음 | `|~ "(?i)<정규식 escape 뒤 LogQL 문자열 escape>"` |
| `range` | `15m`·`1h`(기본)·`6h`·`24h`·`custom` | `start`·`end` |
| `from`·`to` | `range=custom`일 때 KST `YYYY-MM-DDTHH:mm`. 시작 ≥ 지금 - 14일, 시작 < 끝 | `start`·`end` |
| `before` | 나노초 정수 문자열(더 보기) | `end`를 이 값으로 |

응답 `data.result[].values[] = [ns, line]`을 모아 시각 내림차순으로 정렬한다. 줄이 JSON이면 `@timestamp`·`level`·`logger_name`·`message`·`requestId`·`userHash`·`stack_trace`를 쓰고, 아니면 줄 전체를 메시지로 본다. 화면에 내보내기 전에 JWT 모양과 `Bearer <값>`을 `[REDACTED]`로 바꾼다.

수준별 로그 수(지표 화면): `GET /loki/api/v1/query_range?query=sum by (level) (count_over_time({service="server"}[<step>]))&start&end&step=<step>`

## 지표(Prometheus)

`GET /api/v1/query_range?query=<PromQL>&start=<s>&end=<s>&step=<s>`. 조회문은 코드에 고정돼 있고 입력은 `range`(`1h`·`6h`·`24h` 기본·`7d`)뿐이다. step = max(30, 기간 초 / 120)를 30초 단위로 올린 값.

| 패널 | PromQL | 단위 |
| --- | --- | --- |
| 요청/분 | `sum(rate(http_server_requests_seconds_count{job="learnrun-server", uri!~"/actuator.*"}[5m])) * 60` | 건/분 |
| 5xx 비율 | `sum(rate(…{…, status=~"5.."}[5m])) / sum(rate(…[5m]))` | % |
| 응답 시간 p50·p95 | `histogram_quantile(0.5 / 0.95, sum by (le) (rate(http_server_requests_seconds_bucket{job="learnrun-server", uri!~"/actuator.*"}[5m])))` | 초 → ms |
| CPU | `1 - avg(rate(node_cpu_seconds_total{mode="idle"}[5m]))` | % |
| 메모리 사용률 | `1 - node_memory_MemAvailable_bytes / node_memory_MemTotal_bytes` | % |
| 디스크(/) | `1 - node_filesystem_avail_bytes{mountpoint="/"} / node_filesystem_size_bytes{mountpoint="/"}` | % |
| DB 연결 수 | `sum(pg_stat_activity_count{datname="learnrun"})` | 개 |
| DB 크기 | `pg_database_size_bytes{datname="learnrun"}` | bytes |

응답 `data.resultType = "matrix"`, `data.result[] = {metric, values: [[s, "값"]]}`. 값 `NaN`·`+Inf`는 빈 점으로 둔다.

## 알림 상태(Prometheus rules)

`GET /api/v1/rules?type=alert`. 규칙은 `infra/observability/prometheus/rules/alerts.yml`(group `learnrun`, Grafana `rules.yaml`과 같은 세 조건)이다.

| 규칙 `name` | 화면 이름 |
| --- | --- |
| `LearnrunServerDown` | API 서버 응답 없음 |
| `Learnrun5xxRatio` | 5xx 비율 5% 초과 |
| `LearnrunDisk85` | 디스크 85% 이상 |

`state`: `inactive` → 정상, `pending` → 대기, `firing` → 발생. 발생이면 `alerts[].activeAt` 중 가장 이른 값을 보인다. 규칙이 없으면 "규칙 없음"이다.
