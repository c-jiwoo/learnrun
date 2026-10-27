# 화면과 Figma 노드 대응표

디오라마 시안의 화면별 진입점이다. 구현 전에 해당 노드를 Figma MCP의 `get_design_context`와 `get_screenshot`으로 연다.

- 파일: `ElCV7Hu86s9x1dpVbhCpQv`, 페이지: [하이파이 · 디오라마(175:1341)](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=175-1341).
- 노드 URL은 `https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=ID`다. `ID`는 노드 ID의 콜론을 하이픈으로 바꾼 값이다. 예: `190:2` → `190-2`.
- Figma 레이어는 평면 레이어다. 수치·모양을 참고하고 컴포넌트는 [DESIGN.md의 공용 UI 카탈로그](../../DESIGN.md#공용-ui-우선)를 따른다.
- 시안이 바뀌면 이 표도 고친다. 화면 구성은 spec과 함께 확인하고 다르면 spec을 우선한다.
- 관련 스펙의 숫자는 spec 번호다. 여러 기능이 얽힌 화면은 번호를 함께 적었다.
- spec 구현 전 화면은 debug 런처 "LearnRun 화면 프로토타입"에서 상태별로 볼 수 있다. 자세한 내용은 [android/prototype/README.md](../../android/prototype/README.md)에 있다.

## 홈

004 · 단계 여정, 012 · 알림

| 화면 | Figma 노드 | 관련 스펙 |
| --- | --- | --- |
| 홈 · 첫 화면 | [190:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=190-2) | 004 |
| 홈 · 전체 여정 1~30 | [191:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=191-2) | 004 |
| 가입 직후 · 도시 1단계 | [192:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=192-2) | 003·004 |
| 이번 주 목표 달성 | [194:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=194-2) | 012 |
| 새 지형 · 숲 7단계 | [195:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=195-2) | 004 |
| 설산 23단계 | [196:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=196-2) | 004 |
| 30단계 · 우주 | [197:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=197-2) | 004 |
| 단계 시트 · 현재 5단계 | [198:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=198-2) | 004 |
| 단계 시트 · 기록 도전 6단계 | [199:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=199-2) | 004 |
| 단계 시트 · 지난 단계 | [200:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=200-2) | 004 |
| 잠긴 지형 안내 | [201:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=201-2) | 004 |
| 오프라인 배너 | [202:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=202-2) | 001 (동기화) |

## 첫 실행

001 · 가입·동의, 002 · 온보딩, 003 · 첫 측정

| 화면 | Figma 노드 | 관련 스펙 |
| --- | --- | --- |
| 로그인 | [203:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=203-2) | 001 |
| 닉네임 | [204:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=204-2) | 001 |
| 동의 | [205:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=205-2) | 001 |
| 러닝 경험 | [206:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=206-2) | 002 |
| 맞춤 질문 | [207:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=207-2) | 002 |
| 목표 | [208:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=208-2) | 002 |
| 주간 빈도 | [209:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=209-2) | 002 |
| 달리기 알림 | [210:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=210-2) | 002·012 |
| 권한 설명 | [211:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=211-2) | 001 |
| 배터리 안내 | [212:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=212-2) | 001 |
| 첫 측정 준비 | [213:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=213-2) | 003 |
| 측정 결과 | [214:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=214-2) | 003 |
| 시작 단계 추천 | [215:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=215-2) | 003 |
| 조금 쉽게 시작 | [216:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=216-2) | 003 |
| 측정 무효 | [217:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=217-2) | 003 |

## 달리기

005 · 체크인·GPS·날씨, 006 · 기록·코칭·메트로놈, 007 · 인터벌, 008 · 피로

| 화면 | Figma 노드 | 관련 스펙 |
| --- | --- | --- |
| 시작 · 기록 도전 · GPS 찾는 중 | [218:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=218-2) | 005 |
| 시작 · 인터벌 · GPS 잡힘 | [219:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=219-2) | 005·007 |
| 카운트다운 | [220:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=220-2) | 005 |
| 범위 안 · 코칭 음소거 켬 | [221:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=221-2) | 006 |
| 범위 밖 · 메트로놈 꺼짐 | [222:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=222-2) | 006 |
| 인터벌 빠른 구간 | [223:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=223-2) | 007 |
| 케이던스 떨어짐 | [224:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=224-2) | 006·008 |
| 일시정지 | [225:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=225-2) | 006 |
| 자동 일시정지 | [226:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=226-2) | 006 |
| 지도 펼침 | [227:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=227-2) | 006 |
| 목표 도달 | [228:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=228-2) | 006 |
| 종료 확인 | [229:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=229-2) | 006 |
| GPS 약함 | [230:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=230-2) | 006 |
| GPS 끊김 | [231:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=231-2) | 006 |

005 US1(2026-10-22)은 사용자가 제공한 218:2·219:2의 PNG로 오늘 달리기·체크인 카드를 확인했다. US2도 같은 PNG를 참고해 달리기 방식 카드의 3개 방식·휴대폰 위치 선택·요약 펼침을 구현했다. 잠긴 방식은 비활성 선택지와 이유·설정 이동으로 표시하며, 자동 일시정지는 US5에서 달리기 방식 카드를 펼쳤을 때 토글로 바꾸고, 설정 "목표·달리기"에도 같은 프로필 값의 토글을 둔다. Figma 원본은 변경하지 않았다. 지도·날씨와 실제 GPS 표시는 후속 User Story 범위여서 현재는 자리 표시다. 체크인의 필수 응답 검증과 통증 안내 후 다음 구역 이동은 spec의 US1·FR-006을 따른다.

005 US3(2026-10-22)은 같은 PNG와 `DESIGN.md` 토큰으로 하단 GPS 상태·시작 버튼·권한 카드를 연결했다. Figma 조회는 권한 오류로 실패해 기존 PNG를 사용했으며 원본은 수정하지 않았다. 상태 문구는 spec의 "GPS를 찾는 중이에요"·"잡혔어요"·60초 안내를 따른다. 지도 내부 GPS 배지·지도 이미지·날씨는 이번 변경에 포함하지 않았고, 기존 공용 시작 버튼 모양도 유지했다. US2 병합 전이므로 방식 선택 UI와의 통합 검증은 남아 있다.

## 결과

009 · 결과·리포트, 010 · AI 피드백

| 화면 | Figma 노드 | 관련 스펙 |
| --- | --- | --- |
| 통과·승급 | [233:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=233-2) | 009·010 |
| 기록 유지 통과 | [234:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=234-2) | 009·010 |
| 미통과·목표 미달 | [235:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=235-2) | 009·010 |
| 판정 중 | [236:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=236-2) | 009·010 |
| 인터벌 | [237:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=237-2) | 007·009 |
| 지표 그래프 | [238:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=238-2) | 009·010 |
| 인증하기 | [239:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=239-2) | 009·010 |
| 새 지형 첫 도착 | [240:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=240-2) | 004·009 |

## 기록

011 · 기록

| 화면 | Figma 노드 | 관련 스펙 |
| --- | --- | --- |
| 기록 메인 | [241:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=241-2) | 011 |
| 목록 | [242:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=242-2) | 011 |
| 상세 | [243:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=243-2) | 011 |
| 성장세 | [244:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=244-2) | 003·011 |
| 앨범 | [245:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=245-2) | 011 |
| 빈 상태 | [246:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=246-2) | 011 |
| 칼로리·체중 | [247:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=247-2) | 011 |

## 설정

001 · 계정·동의, 002 · 목표, 012 · 알림, 013 · 워치

| 화면 | Figma 노드 | 관련 스펙 |
| --- | --- | --- |
| 설정 메인 | [176:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=176-2) | 001·002·012·013 |
| 프로필·체중 | [177:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=177-2) | 001·011 (체중 연계) |
| 로그아웃 | [178:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=178-2) | 001 |
| 계정 삭제 1/2 | [179:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=179-2) | 001 |
| 계정 삭제 2/2 | [180:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=180-2) | 001 |
| 목표·주간 빈도 | [181:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=181-2) | 002 |
| 알림 · 기본(꺼짐) | [182:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=182-2) | 012 |
| 알림 · 켬 | [183:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=183-2) | 012 |
| 알림 · 요일 없음 | [184:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=184-2) | 012 |
| 알림 · 권한 거부 | [185:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=185-2) | 012 |
| 권한 상태 | [186:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=186-2) | 001 |
| 워치·헬스 커넥트 | [187:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=187-2) | 013 |
| 개인정보·동의 | [188:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=188-2) | 001·010 |

## 디버그

015 · 러닝 시뮬레이터

| 화면 | Figma 노드 | 관련 스펙 |
| --- | --- | --- |
| 015 러닝 시뮬레이터(debug 전용) | 없음 | 015 |

- 진입: debug `AndroidManifest`의 런처 항목으로 연다. 메인 내비게이션에는 없고 release에는 포함하지 않는다.
- 구현 위치: `android/app/src/debug/kotlin/com/learnrun/app/simulator/ui/`의 `com.learnrun.app.simulator.ui.SimulatorActivity`와 Composable `SimulatorScreen`.
- Figma 노드 없이 `core/designsystem` 컴포넌트와 `LearnRunTheme` 토큰만 쓴다. 새 디자인 토큰은 없다.
- 구성(015 FR-001·FR-002·FR-014, T046): 기본 시나리오 목록에서 선택, 시작 전 가상 러너 체력 preset(`BEGINNER`·`NORMAL`·`TRAINED`) 선택과 기본값(평소 페이스·최대 심박·케이던스) 편집, 실행 시작·중단, 배속 1x·10x·60x, 일시정지·재개.
- 재생 상태와 앱 달리기 상태는 따로 표시한다. 웹 서버 켜기·끄기, 접속 토큰, 실패 사유를 표시한다. 토큰은 화면에만 표시하고 로그에 남기거나 클립보드에 자동 복사하지 않는다.
- 스펙과 다른 점: 현재 확인된 차이 없음.
## 친구

014 · 친구(MVP2)

2026-10-26 기준 디오라마 시안에 친구 화면이 없다. 아래 화면은 US1 화면 작업(014 tasks T036~T038) 전에 디자인 담당에게 받아 노드를 적는다. 받기 전에는 구현하지 않는다(014 tasks T004).

| 화면 | Figma 노드 | 관련 스펙 |
| --- | --- | --- |
| 친구 탭(내 코드·받은 요청·보낸 요청·친구 목록·빈 상태) | 시안 없음 | 014 |
| 친구 추가(코드 입력·결과 문구) | 시안 없음 | 014 |
| 설정 > 친구(알리기·받기 토글, 권한 안내, 코드 다시 만들기) | 시안 없음 | 014 |
| 차단 목록 | 시안 없음 | 014 |
| 첫 친구 질문 dialog | 시안 없음 | 014 |

## 부품

지도와 설정 소품이다. 관련 스펙은 사용하는 화면을 기준으로 적었다.

| 화면 | Figma 노드 | 관련 스펙 |
| --- | --- | --- |
| 달리기 지도 · 달리는 중 | [248:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=248-2) | 006 |
| 달리기 지도 · GPS 찾는 중 | [249:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=249-2) | 005·006 |
| 달리기 지도 · 내 위치 핀 | [250:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=250-2) | 005·006 |
| 설정 소품 · 알림 켬 | [251:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=251-2) | 012 |
| 설정 소품 · 알림 꺼짐 | [252:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=252-2) | 012 |
| 설정 소품 · 목표 스톱워치 | [253:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=253-2) | 002 |
| 설정 소품 · 워치 꺼짐 | [254:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=254-2) | 013 |
| 설정 소품 · 동의 방패 | [255:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=255-2) | 001·010 |
| 설정 소품 · 권한 | [256:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=256-2) | 001 |
| 설정 소품 · 계정 삭제 | [257:2](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=257-2) | 001 |

## 디오라마 적용에서 시안과 다르게 둔 곳

동작을 바꾸지 않고 겉모습만 바꿨다. 시안에만 있는 기능·데이터는 해당 spec 구현 때 넣는다.

### 공용 부품

- 하단 메뉴 아일랜드는 뒤 흐림(backdrop blur)과 1px 흰 테두리 없이 반투명 면만 쓴다.
- 하단 시트 안쪽 여백은 간격 토큰에 맞췄다(12/20/24 + 내비게이션 바).
- 지형 엠블럼의 하늘색은 `LearnRunTheme.zones` 토큰을 써서 우주 지평선색이 원본과 조금 다르다.
- 설정 소품 글자는 11sp 밑으로 줄이지 않는다. 스위치 꺼짐 색은 `keyDisabled`를 쓴다.
- `RunMap`은 권한 없음·위치 꺼짐·GPS 안 씀 상태에서 내 위치 점을 그리지 않는다. 회색 점은 GPS 끊김에만 쓴다. 카운트다운 지도 위아래 여백은 30/30이다.

### 첫 실행

- 섬 이름표·옵션 설명·"기본 추천"·필수/선택 태그·닉네임 글자 수 같은 장식 문구는 넣지 않았다.
- 가입 진행은 코드 단계대로 "가입 n / 3"(닉네임·생년월일·동의), 온보딩은 "질문 n / 5"로 표시한다.
- 온보딩·권한·배터리 화면에는 뒤로 키를 넣지 않았다. 뒤로 가기 콜백이 없고, 설정에서 다시 들어오는 경로도 있기 때문이다.
- 생년월일 화면은 시안이 없어 닉네임 장면을 다시 쓴다. 목표 축은 코드대로 시간·거리·기록 3개다.
- 알림 단계 화면은 012 모듈이 그리므로 가로등 장면을 넣지 않았다.
- 012 `RunReminderPrompt`(210:2)는 제목이 spec 문구라 한 줄이고, 그만큼 카드가 시안보다 올라간다. 요일 안내 띠는 요일을 고르기 전부터 보이고, 요일 없이 켜고 "다음"을 누르면 요일 키에 주의 테두리를 더한다. 시간 키는 시안처럼 옅은 회색 칸이다.
- debug 갤러리의 210:2는 002 화면 틀 대신 첫 실행 틀(`FirstRunScaffold`·`FirstRunReminderBell`)에 012 `RunReminderPromptForm`·`RunReminderPromptActions`를 넣어 그린다.
- 가입 거절 다이얼로그는 버튼 test tag 때문에 Material `AlertDialog`를 유지했다. 제목 크기는 `headline`(23sp)을 쓴다.
- 가입 동의의 선택 항목(학습 활용)은 시안의 체크 칸 대신 스위치를 쓴다. 접근성 역할이 스위치라서 모양도 맞췄다. 필수 항목 카드의 보라 lip과 보내는 것·보내지 않는 것 칸의 lip은 넣지 않았다.

### 측정 결과

- "첫 측정 완료" 알약, +10 XP, 지형 안내 같은 시안 문구는 넣지 않았다.
- 뒤로 가기 콜백이 없어 뒤로 키·진행 막대를 넣지 않았다.
- "조금 쉽게 시작"(`AllDObRecommendEasy`)은 지금 동작이 바로 확정이라 별도 화면을 만들지 않았다.
- 출발 단계 추천·조금 쉽게 시작의 큰 제목은 `headlineLarge`(27sp)를 쓴다. 시안 글자(약 30sp)에 맞는 토큰이 없다. 지형 엠블럼은 시안 내보내기에서 잘려 보여 앱 엠블럼을 그대로 쓴다.
- 측정 무효 지도는 경로 데이터가 없어 거리를 0m로 표시하고 상태 점만 그린다. 장면 높이는 화면 높이 비율로 잡는다.

### 홈

- 작은 화면 테스트 때문에 이번 주 진행을 위쪽 배너로 올렸다. 배너에는 현재 단계·목표·페이스 범위를 표시한다.
- 최고 단계에서는 다음 섬을 표시하지 않는다. 추천 알약 문구는 "다음 추천"을 쓴다.
- XP·연속 기록 헤더, 노드 깃발 개수, 단계 시트, 잠긴 지형 안내, 전체 여정 지도, 오프라인 배너, 새 지형 안내, 노드 탭 동작은 시안에만 있어 넣지 않았다.
- 단계 선택 패널(`RunSelectionPanel`)은 005 시작 화면 안에서 보이므로 "달리기 시작"에 적었다.
- 012 홈 위 줄(`HomeEngagementBar`)은 004 머리 줄과 같은 모양이지만 지형을 모르는 slot이라 우주 지형(어두운 하늘)에서도 글자를 밝게 바꾸지 않는다.
- 012 목표 달성 카드(194:2)는 004 안내 카드 모양을 따른다. 설명은 "연속 5주가 됐어요"와 알림이 켜져 있을 때 "이번 주 달리기 알림은 쉬어요" 두 줄이고, 깃발 옆 수는 "3/3"으로 쓴다.

### 달리기 시작

- 지도는 `RunMap`의 도심 격자(`RunMapScenery.CITY_GRID`)라 시안과 비슷하지만 블록 배치는 다르다. 내 위치 표시(찾는 중 점선 원·핀)는 GPS 상태라 남겼다. GPS 태그에는 오차 값을 넣지 않는다. `PreRunState`에 정확도가 없다.
- 날씨 칩 둘째 줄은 "돌아올 때 맞바람" 대신 이후 시간 풍향·풍속을 한 줄로 쓴다(FR-023). 출처 "기상청"은 지도 오른쪽 아래에 둔다.
- 헤더 제목의 목표는 005 표기("22:00 이어 달리기")를 그대로 쓴다.
- 오늘의 달리기 카드의 종류 선택은 시안처럼 한 홈 안의 세 칸으로 보이지만, 인터벌 칸은 세그먼트가 아니라 기록 유지 옆에 붙은 스위치다(004 규칙: 인터벌은 기록 유지 자리에서만). 인터벌을 켜면 기록 유지 칸은 흰 키로, 인터벌 칸은 주요 색 키로 보인다. 기록 도전을 고르면 인터벌 칸은 누를 수 없는 회색 글자로만 남는다.
- 단계 줄은 "단계는 홈에서 골라요" 대신 현재 단계와 낮은 단계 선택 메뉴를 둔다(004 낮은 단계 선택). 목표 줄은 "편한 페이스 범위" 대신 이번 달리기 단계·목표·페이스를 보여 준다.
- 인터벌 구성(007 `IntervalPlanSection`)은 시안처럼 오늘의 달리기 카드 안에 둔다. 첫 줄은 "인터벌 구성" 대신 SC-002 문구("오늘은 빠르게 6번 달려요")를 쓰고, 빠르게·천천히는 한 줄("빠르게 1분 + 천천히 2분 × 6")이며 줄 오른쪽 강도 문구는 없다. 아래 상자는 "완료하면 기록 유지 1회로 인정해요" 대신 빠른 구간 목표 페이스·회복 구간을 보여 준다. 인터벌일 때는 단계 선택(004 낮은 단계)을 "이번 달리기" 한 줄로 줄여 구성 위에 둔다.
- 몸 상태 카드 제목 줄 오른쪽에 "다음"(체크인 확인, FR-006), 달리기 방식 카드 제목 옆에 "접기"를 둔다. 두 링크는 터치 영역을 48dp로 두되 줄 높이는 늘리지 않는다. 하단 상태 문구는 spec 문구("GPS를 찾는 중이에요"·"잡혔어요")를 쓴다.
- 카운트다운(220:2)은 feature/prerun에 아직 없어 적용하지 않았다.

### 달리기

- 코칭 음소거 키, 지도 펼침·당김 손잡이, 음성 말풍선, 목표 도달·종료 확인 화면, GPS 끊김 화면은 지금 동작에 없어 넣지 않았다.
- 남은 값 진행 막대·연속 구간, 구간별 페이스 색, 인터벌 미니 띠·다음 구간은 데이터가 없어 넣지 않았다.
- 인터벌 카드와 메트로놈 제안을 위로 올렸다.
- 메트로놈 키는 켜면 주요색, 끄면 흰 키캡을 쓴다. 시안 주석의 "꺼짐=빨강"과 다르다. 지금 기본이 꺼짐이라 경고처럼 읽히지 않게 했다.
- 케이던스 떨어짐(224:2)·GPS 약함(230:2) 시안은 남은 시간·현재 페이스 숫자가 다른 상태 시안보다 5~10% 크고, 230은 지표 카드가 페이스 카드에 겹친다. 상태마다 글자 크기를 바꾸지 않고 다른 달리기 상태와 같은 크기로 둔다.
- 펼친 지도(227:2) 아래 시트는 시안처럼 지표 아래를 비우되, 시트 면은 화면 끝까지 채운다.
- 인터벌 구간 띠는 칸 안쪽 아래 그림자 없이 평평하게 그린다.

### 결과

- 블록 순서는 spec FR-008(판정 → 경로 → 요약 → 인터벌 → 피로 → 고칠 점·추천·AI → 체감 강도 → 맨 아래)을 따른다. 시안은 경로가 코치 카드 뒤에 있다.
- XP는 판정 줄과 같은 블록에 둬야 해서 머리 섬 노드 옆 알약으로만 보인다. 시안의 XP·이번 주 카드는 넣지 않았다(이번 주 진행 데이터가 결과 화면에 없다).
- 결과 화면 안 "결과 그래프" 미니 차트·지표 칩·피로 구간 막대는 넣지 않았다. 차트 데이터는 지표 그래프 화면에만 있어 맨 아래 "결과 그래프" 한 줄 카드로 연다.
- 머리 섬은 이번 단계 섬과 노드 하나만 그린다. 지난 단계 체크 노드, 승급·지형 열림 태그, 판정 중 모래시계 링, 깃발·"오늘" 표시는 데이터가 없어 넣지 않았다. 제목은 판정별 고정 문구다.
- 판정 카드의 "완료 · 최대 연속 …"·"승급 · …" 줄은 결과 상태에 값이 없어 넣지 않았다. 목표 거리 기록·목표 시간·구간 페이스 고르기 줄만 있다.
- 경로 범례와 "반환 코스" 같은 코스 이름, 코치 한마디의 "도움이 됐어요" 반응은 동작이 없어 넣지 않았다.
- 체감 강도 제목은 spec 문구 "얼마나 힘들었나요?"를 쓴다.
- 인터벌 구간별 기록은 계약(007 interval-result)대로 빠른·회복 구간을 모두 막대로 보인다. 시안의 구간 막대 그림과 기준선은 넣지 않았다.
- 지표 그래프의 시간·거리 전환, 섬 그림, 커서 지점 거리, 지표별 부제(범위·피로 시작)는 데이터가 없어 넣지 않았다.
- 인증하기 시트는 비교 문구 스위치와 공유하기만 있다. 배경 고르기(섬 장면·앨범·촬영), 카드 자동으로 만들기, 이미지 저장, 카드 위 지형 배지·LEARN RUN 표시는 동작이 없어 넣지 않았다. 사진이 없으면 미리보기 배경에 그 단계 섬을 그린다.
- 새 지형 첫 도착(240:2)은 결과 흐름에 해당 상태가 없어 이번에 만들지 않았다.

### 설정

- 권한 화면에는 권한 키캡 소품을 넣지 않았다. 그림의 알림 꺼짐 표시가 고정돼 있어 실제 상태와 어긋나기 때문이다.
- 하위 화면에는 `onBack`이 없어 뒤로 키를 넣지 않았다.
- 설정 메인 계정 영역은 일반 행으로 둔다. 아바타·지형·XP 요약 데이터가 없기 때문이다.
- 현재 값 표시와 메인에서 바로 켜는 스위치는 넣지 않았다.
- 삭제 1단계의 "로그아웃만 하기"와 2단계의 "확인했어요" 체크는 넣지 않았다.
- 목표 화면 빈도는 기존 −/+ 조절기를 쓴다.
- 알림·워치 설정은 012 `NotificationSettingsScreen`·013 `WatchSettingsScreen`에 디오라마를 입혔다. 앱 모듈의 디자인 데모 화면은 지웠다.
- 알림 꺼짐 안내는 spec 문구 "꺼져 있어요. 켜면 고른 요일에 알려 드려요"라 한 줄이 되어 아래 카드가 시안(182:2)보다 조금 올라간다.
- 알림 권한 안내 면은 시안 색에 맞는 토큰이 없어 `warningBackground`에 `cautionLip`을 깐다.

### 기록

- 기록 메인(241:2)의 성장세 카드와 "지난 달리기 · 전체", 목록 화면(242:2)·성장세(244:2)·칼로리·체중(247:2)은 아직 화면이 없어 넣지 않았다. 지난 달리기는 기록 메인 맨 아래에 이어 그린다.
- 목록 항목에는 단계 번호가 없어 "기록 유지 · 5단계" 대신 종류만 쓰고, 섬 썸네일은 지금 단계 섬을 쓴다. "승급" 배지 대신 저장된 판정(통과·미통과·판정 중)을 쓴다.
- 1km 구간 평균 카드에는 목표 페이스 범위 데이터가 없어 초록 띠를 그리지 않는다. 이번 주 카드는 "연속 N주" 대신 완료 수만 쓰고, 난이도를 아래에 따로 적는다.
- 누적 거리 그림은 에펠탑·롯데월드타워·한라산·에베레스트를 지형 토큰 색으로 단순하게 그렸다. 숫자는 기존 형식(86.40 km)을 쓴다.
- 앨범 카드는 최근 기록 날짜 네 개를 지형 섬 타일로 보여 준다. 앨범 진입 버튼은 이 카드의 "전체"로 옮겼다.
- 첫 측정 전(246:2)의 출발선 섬은 첫 실행 도시 섬 장면(START)을 다시 써서 1단계 노드가 보인다. 버튼 글자는 상황별 이어 하기 문구(첫 측정 시작·온보딩 이어 하기·측정 결과에서 이어 하기)를 쓴다.
- 기록 상세(243:2)의 공유 키, 섬 위 경로·완료 노드, 페이스 흐름 그래프, 달린 경로 지도, 평균 심박은 데이터나 연결이 없어 넣지 않았다. 그래프는 "그래프 보기"로 009 지표 그래프를 연다. spec FR-002·014의 총 시간·이동 시간·걸음 수·당시 단계·판정 근거 줄은 그대로 둔다.
- 앨범(245:2)의 거리·승급 수, 날짜별 거리, 이전 달 묶음, 오늘 빈 칸은 데이터가 없어 넣지 않았다. 대신 이번 달 달린 날·사진 카드·하루 여러 번 수를 위에 두고, 사진 카드는 강변 섬, 자동 카드는 도시 섬 타일로 구분한다. 날짜 순서는 spec대로 최신순이다.

## 시안과 스펙이 다른 점(확인 필요)

- 009 지표 그래프(238:2)는 2026-10-27 Figma 조회가 편집 권한 오류로 막혀 시안을 열지 못한 채 spec FR-022~FR-028과 기존 토큰으로 구현했다(T065~T067). 위에서 아래로 띠 범례, 커서 시각, 페이스·GAP·케이던스·고도(·심박) 순서의 작은 차트를 흰 카드 하나에 쌓는다. 띠 색은 DESIGN.md 차트 띠 표를 따른다. 같은 날 디오라마 적용에서 시안 PNG에 맞춰 커서 시각 줄과 지표마다 카드를 나누고, 지표별 색 점·커서 값 색을 넣었다.

- 011 T062 누적 거리 카드는 241:2의 대략적인 배치를 참고하고 spec FR-015~018을 우선한다. 2026-10-26 Figma 접근 거부 뒤 사용자가 승인한 근사 배치로 기존 보상 헤더 아래에 총 거리와 비교 문구를 둔다. 기존 테마 토큰과 공용 카드를 쓰며 새 그림이나 픽셀 일치를 주장하지 않는다.
- 011 US5 앨범(245:2)은 2026-10-26 Figma 조회가 편집 권한 오류로 차단된 상태에서, 사용자가 승인한 대략적인 배치와 기존 테마 토큰으로 구현했다. 이번 달 기본·월 이동·4×4 날짜 페이지·하루 시트·저장된 카드 원본 보기는 FR-021~023을 따른다. 픽셀 일치는 검증하지 않았다.

- 011 US1 구현은 사용자 요청에 따라 목록(242:2)·상세(243:2)·빈 기록(246:2)의 대략적인 배치만 참고한다. 연한 배경·흰 카드·목록 행·상세 2열 지표와 첫 측정 안내를 기존 토큰으로 구성하며 픽셀 일치를 주장하지 않는다. 필터·주별 묶음·성장세·앨범·체중 및 새 디오라마 그림은 이번 Phase 3 범위에 넣지 않는다. 009 지표 그래프 화면은 담당 구현 이후 연결한다.

- 002 목표·주간 빈도(181:2)는 FR-018 개정에 따라 축·목표 값을 즉시 적용하고, 주간 빈도 예약만 표시·취소한다. 스테이지가 있으면 "주간 빈도는 다음 주 월요일부터 적용돼요"를 표시하고, 저장 결과는 즉시 적용·예약·동시 적용을 구분한다. 2026-10-26에는 Figma MCP가 없어 사용자 확인을 받고 기존 화면 구조와 스타일을 유지한 채 상태·문구만 수정했다(T098).
- 1단계 목표 시간이 홈에서는 12분, 시작 단계 추천에서는 16분이다. 구현 전에 spec의 목표 시간을 확인하고 두 화면을 맞춘다.
- 시안에는 메트로놈이 기본으로 켜진 표현이 있다. 006 FR-026·028은 케이던스가 떨어질 때 자동으로 켜지도록 정한다. 기본 상태와 자동 켜짐 조건은 spec을 따른다.
- 일부 데모 숫자가 화면마다 다르다. 데모용 수치를 실제 목표·기록의 기본값으로 옮기지 않는다.
- 005 시작 화면: 시안은 달리기 방식을 펼친 상태만 있다. FR-002는 지난 값이 있으면 방식·휴대폰 위치·자동 일시정지를 한 줄 요약으로 접는다. 프로토타입은 두 상태를 모두 만들었다.
- 005 시작 화면: 통증 부위 선택(FR-005·FR-010), 위치 권한 안내 카드(FR-021), 강풍 안내(FR-024)는 시안이 없다. 프로토타입에도 아직 없다.
- 005 시작 화면 GPS 태그: 시안 문구는 "GPS 찾는 중"이고, 프로토타입은 `core:domain`의 `PreRunPhrases`에 등록된 "GPS를 찾는 중이에요"를 쓴다.
- 005 인터벌 구성의 "천천히" 색: 시안은 초록이고 DESIGN.md의 `intervalEasy`는 파랑이다. 프로토타입은 토큰을 따랐다. 007 `IntervalPlanSection`과 같은 내용이라 도입할 때 하나로 합친다.
- 시안 값 중 토큰이 없어 가까운 토큰으로 맞춘 것: 버튼 글자 17sp → `title`(16), 카운트다운 제목 28sp → `display`(32), 카운트다운 숫자 #3D5AFE → `primaryText`다. 세그먼트·안쪽 박스의 안쪽 그림자(inset)는 생략했다.
- 005 시작 화면(218:2·219:2)은 날씨·GPS 상태를 맨 위 지도에 칩으로 두고 시작 버튼을 맨 아래에 둔다. 005 FR-002는 체크인 → 달리기 방식 → 날씨 → GPS 대기 → 시작을 한 화면 흐름으로 묶는다고 정한다. 흐름(앞 단계를 GPS 대기 중에도 답할 수 있음)은 같고 배치만 달라서 뼈대는 시안 배치를 따른다. 날씨 섹션(US4)과 GPS 표시(US3)를 만들 때 다시 확인한다.
- 005 측정 모드 시작 화면은 맨 위에 003 첫 측정 안내 카드(213:2)를 두고 오늘의 달리기·몸 상태 카드를 뺀다(005 FR-002·FR-005).
- 012는 주간 목표를 채운 즉시 연속 기록을 늘린다(012 FR-007, 2026-10-22). 결과 화면(234:2) 부제의 "· 연속 5주"는 구현하지 않는다. 결과 화면에는 연속 기록을 표시하지 않는다. 홈 목표 달성 카드(194:2)의 "일요일이 지나면 5주 연속이 돼요"와 홈 상단 "4주 연속"은 바로 늘어난 값(5주)으로 고친다.
- 012 알림 미리보기(183:2)는 알림 한 덩어리로 두고 돌아보기용 별도 버튼을 넣지 않는다. 알림을 누르면 돌아보기 유무와 상관없이 005 시작 화면으로 간다(012 FR-018).
- 온보딩 달리기 알림(210:2) 제목 "달릴 날 아침에 알려 드릴까요?"는 알림 요일을 달리기 요일처럼 읽히게 한다. spec 문구 "달리기 알림을 받을까요?"(002 FR-025, 012 FR-020)를 따른다.
- 012 알림 설정(182~185:2) 머리에는 설정 소품 알람 시계를 둔다(켜면 주황, 권한이 없으면 금지 표시). 시간은 키를 누르면 시계 선택기(다이얼로그)를 연다. 정확한 알람이 꺼져 있으면 "정시에 받기" 링크를 더한다(012 T068). 다른 기기가 알림 기기면 "다른 기기에서 받고 있어요" 안내만 하고 기기 선택은 두지 않는다(FR-026).
- 온보딩 달리기 알림(210:2)의 진행 표시·뒤로·디오라마 그림은 002 화면 틀이 그린다. 012 `RunReminderPrompt`는 제목부터 "건너뛰기"까지만 그린다.
- 013 워치·헬스 커넥트(187:2)는 "연결 안 됨" 한 가지 상태만 그렸다. 나머지 상태는 spec US1·US5에 맞춰 같은 카드 안에 안내 문구와 보조 버튼(워치에 앱 설치, 워치에서 권한 허용, Health Connect 권한 허용·설정 열기)을 더했다. 연결한 뒤에는 "이렇게 연결해요" 카드를 숨기고, 하단 버튼을 "연결 해제"로 바꾼다.
