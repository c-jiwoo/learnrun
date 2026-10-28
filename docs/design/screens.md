# 화면과 Figma 노드 대응표

디오라마 시안의 화면별 진입점이다. 구현 전에 해당 노드를 Figma MCP의 `get_design_context`와 `get_screenshot`으로 연다.

- 파일: `ElCV7Hu86s9x1dpVbhCpQv`, 페이지: [하이파이 · 디오라마(175:1341)](https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=175-1341).
- 노드 URL은 `https://www.figma.com/design/ElCV7Hu86s9x1dpVbhCpQv?node-id=ID`다. `ID`는 노드 ID의 콜론을 하이픈으로 바꾼 값이다. 예: `190:2` → `190-2`.
- Figma 레이어는 평면 레이어다. 수치·모양을 참고하고 컴포넌트는 [DESIGN.md의 공용 UI 카탈로그](../../DESIGN.md#공용-ui-우선)를 따른다.
- 시안이 바뀌면 이 표도 고친다. 화면 구성은 spec과 함께 확인하고 다르면 spec을 우선한다.
- 관련 스펙의 숫자는 spec 번호다. 여러 기능이 얽힌 화면은 번호를 함께 적었다.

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

010 P7(2026-10-28)은 Figma MCP 조회가 권한 오류로 막혀, 사용자가 제공한 `Learn Run.zip`의 `결과.png`를 참조했다. 코치 문장 카드의 "도움이 됐어요" 동작을 기존 AI 카드와 공용 `LearnRunTextButton`으로 연결하고 저장 후 비활성화한다. Figma 원본은 수정하지 않았다.

- 2026-10-28 S15P31E104-277: 사용자 제공 `Learn Run.zip`의 `결과.png`와 기존 카드·문구 토큰을 참고했다. 대기→완료 고정 높이는 시안의 특정 dp 값을 추측하지 않고 010 FR-016과 최대 문장량을 기준으로 측정한다. 시안과 픽셀 일치는 검증하지 않았다.
- 2026-10-28 S15P31E104-276: Figma MCP 조회가 권한 오류로 막혀 사용자가 제공한 `Learn Run.zip`의 `결과.png`를 참고했다. 미동의 안내는 010 FR-018을 우선하며, 기존 `AiFeedbackConsentNotice`를 결과 화면 AI 자리에 연결한다. Figma 수정과 픽셀 일치 검증은 하지 않았다.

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

2026-10-26 기준 디오라마 시안에 친구 화면이 없다. 2026-10-27 사용자 결정으로 시안 없이 spec과 `core/designsystem` 공용 컴포넌트(`LearnRunTextField`·`LearnRunListRow`·`LearnRunEmptyState` 등)로 먼저 구현했다(014 T036~T038). 친구 기능은 `AppFeatureFlags.friendsEnabled`로 꺼져 있어 사용자에게 보이지 않는다. 시안을 받으면 노드를 적고 화면을 맞춘다(014 tasks T004).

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

## 시안과 스펙이 다른 점(확인 필요)

- 011 US3 성장세(244:2)는 2026-10-26 Figma 디자인 컨텍스트·스크린샷 조회가 편집 권한 오류로 거부된 이력에 따라, 사용자가 승인한 대략 배치로 구현했다. 기존 카드·테마·LineChart만 사용하며 픽셀 일치를 주장하지 않는다. 011 FR-011~014에 맞춰 측정 구성별 지속 시간과 도전 이동 시간, 실측 완주와 예상 점을 분리하고 사다리 교체 이력을 그래프 아래에 둔다. 004 단계 화면 디자인은 변경하지 않았다.
- 009 지표 그래프(238:2)는 2026-10-27 Figma 조회가 편집 권한 오류로 막혀 시안을 열지 못한 채 spec FR-022~FR-028과 기존 토큰으로 구현했다(T065~T067). 위에서 아래로 띠 범례, 커서 시각, 페이스·GAP·케이던스·고도(·심박) 순서의 작은 차트를 흰 카드 하나에 쌓는다. 띠 색은 DESIGN.md 차트 띠 표를 따른다. 시안을 열 수 있게 되면 배치와 띠 색을 다시 맞춘다.

- 011 T062 누적 거리 카드는 241:2의 대략적인 배치를 참고하고 spec FR-015~018을 우선한다. 2026-10-26 Figma 접근 거부 뒤 사용자가 승인한 근사 배치로 기존 보상 헤더 아래에 총 거리와 비교 문구를 둔다. 기존 테마 토큰과 공용 카드를 쓰며 새 그림이나 픽셀 일치를 주장하지 않는다.
- 011 US5 앨범(245:2)은 2026-10-26 Figma 조회가 편집 권한 오류로 차단된 상태에서, 사용자가 승인한 대략적인 배치와 기존 테마 토큰으로 구현했다. 이번 달 기본·월 이동·4×4 날짜 페이지·하루 시트·저장된 카드 원본 보기는 FR-021~023을 따른다. 픽셀 일치는 검증하지 않았다.

- 011 US1 구현은 사용자 요청에 따라 목록(242:2)·상세(243:2)·빈 기록(246:2)의 대략적인 배치만 참고한다. 연한 배경·흰 카드·목록 행·상세 2열 지표와 첫 측정 안내를 기존 토큰으로 구성하며 픽셀 일치를 주장하지 않는다. 필터·주별 묶음·성장세·앨범·체중 및 새 디오라마 그림은 이번 Phase 3 범위에 넣지 않는다. 009 지표 그래프 화면은 담당 구현 이후 연결한다.

- 002 목표·주간 빈도(181:2)는 FR-018 개정에 따라 축·목표 값을 즉시 적용하고, 주간 빈도 예약만 표시·취소한다. 스테이지가 있으면 "주간 빈도는 다음 주 월요일부터 적용돼요"를 표시하고, 저장 결과는 즉시 적용·예약·동시 적용을 구분한다. 2026-10-26에는 Figma MCP가 없어 사용자 확인을 받고 기존 화면 구조와 스타일을 유지한 채 상태·문구만 수정했다(T098).
- 1단계 목표 시간이 홈에서는 12분, 시작 단계 추천에서는 16분이다. 구현 전에 spec의 목표 시간을 확인하고 두 화면을 맞춘다.
- 시안에는 메트로놈이 기본으로 켜진 표현이 있다. 006 FR-026·028은 케이던스가 떨어질 때 자동으로 켜지도록 정한다. 기본 상태와 자동 켜짐 조건은 spec을 따른다.
- 일부 데모 숫자가 화면마다 다르다. 데모용 수치를 실제 목표·기록의 기본값으로 옮기지 않는다.
- 005 시작 화면(218:2·219:2)은 날씨·GPS 상태를 맨 위 지도에 칩으로 두고 시작 버튼을 맨 아래에 둔다. 005 FR-002는 체크인 → 달리기 방식 → 날씨 → GPS 대기 → 시작을 한 화면 흐름으로 묶는다고 정한다. 흐름(앞 단계를 GPS 대기 중에도 답할 수 있음)은 같고 배치만 달라서 뼈대는 시안 배치를 따른다. 날씨 섹션(US4)과 GPS 표시(US3)를 만들 때 다시 확인한다.
- 005 측정 모드 시작 화면은 맨 위에 003 첫 측정 안내 카드(213:2)를 두고 오늘의 달리기·몸 상태 카드를 뺀다(005 FR-002·FR-005).
- 012는 주간 목표를 채운 즉시 연속 기록을 늘린다(012 FR-007, 2026-10-22). 결과 화면(234:2) 부제의 "· 연속 5주"는 구현하지 않는다. 결과 화면에는 연속 기록을 표시하지 않는다. 홈 목표 달성 카드(194:2)의 "일요일이 지나면 5주 연속이 돼요"와 홈 상단 "4주 연속"은 바로 늘어난 값(5주)으로 고친다.
- 012 알림 미리보기(183:2)는 알림 한 덩어리로 두고 돌아보기용 별도 버튼을 넣지 않는다. 알림을 누르면 돌아보기 유무와 상관없이 005 시작 화면으로 간다(012 FR-018).
- 온보딩 달리기 알림(210:2) 제목 "달릴 날 아침에 알려 드릴까요?"는 알림 요일을 달리기 요일처럼 읽히게 한다. spec 문구 "달리기 알림을 받을까요?"(002 FR-025, 012 FR-020)를 따른다.
- 012 알림 설정(182~185:2)의 알람 시계 그림은 에셋이 없어 아직 넣지 않았다(2026-10-23). 시간 값은 "오전 7:00" 한 줄로 쓰고, 정확한 알람이 꺼져 있으면 "정시에 받기" 링크를 더한다(012 T068). 다른 기기가 알림 기기면 "다른 기기에서 받고 있어요" 안내만 하고 기기 선택은 두지 않는다(FR-026).
- 온보딩 달리기 알림(210:2)의 진행 표시·뒤로·디오라마 그림은 002 화면 틀이 그린다. 012 `RunReminderPrompt`는 제목부터 "건너뛰기"까지만 그린다.
- 013 워치·헬스 커넥트(187:2)는 "연결 안 됨" 한 가지 상태만 그렸다. 나머지 상태는 spec US1·US5에 맞춰 같은 카드 안에 안내 문구와 보조 버튼(워치에 앱 설치, 워치에서 권한 허용, Health Connect 권한 허용·설정 열기)을 더했다. 연결한 뒤에는 "이렇게 연결해요" 카드를 숨기고, 하단 버튼을 "연결 해제"로 바꾼다. 상태 태그는 아직 아랫단(lip) 없이 그린다.
- 016 어드민 웹(로그인·현황·유저 목록·유저 상세·감사 로그·시스템 정보)은 Figma 시안이 없다. tailnet 전용 운영 도구라 [DESIGN.md의 웹 어드민 절](../../DESIGN.md#웹-어드민016) 토큰과 웹 공용 UI로만 만든다. 시안이 생기면 이 표에 노드를 더한다.

- 011 US6 칼로리·체중(247:2)은 2026-10-26 Figma get_design_context·get_screenshot의 편집 권한 거부 이력과 사용자가 승인한 근사 배치를 따른다. FR-024~027·FR-038을 우선해 저장 칼로리 카드, 기본 접힘 체중 추이, 직접 입력을 기존 테마·공용 컴포넌트로 구성했다. 픽셀 일치는 검증하지 않았다.
