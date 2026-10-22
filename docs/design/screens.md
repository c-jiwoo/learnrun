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
- 가입 거절 다이얼로그는 버튼 test tag 때문에 Material `AlertDialog`를 유지했다. 제목 크기는 `headline`(23sp)을 쓴다.

### 측정 결과

- "첫 측정 완료" 알약, +10 XP, 지형 안내 같은 시안 문구는 넣지 않았다.
- 뒤로 가기 콜백이 없어 뒤로 키·진행 막대를 넣지 않았다.
- "조금 쉽게 시작"(`AllDObRecommendEasy`)은 지금 동작이 바로 확정이라 별도 화면을 만들지 않았다.
- 측정 무효 지도는 경로 데이터가 없어 거리를 0m로 표시하고 상태 점만 그린다. 장면 높이는 화면 높이 비율로 잡는다.

### 홈

- 작은 화면 테스트 때문에 이번 주 진행을 위쪽 배너로 올렸다. 배너에는 현재 단계·목표·페이스 범위를 표시한다.
- 최고 단계에서는 다음 섬을 표시하지 않는다. 추천 알약 문구는 "다음 추천"을 쓴다.
- XP·연속 기록 헤더, 노드 깃발 개수, 단계 시트, 잠긴 지형 안내, 전체 여정 지도, 오프라인 배너, 새 지형 안내, 노드 탭 동작은 시안에만 있어 넣지 않았다.
- 단계 선택 패널(`RunSelectionPanel`)은 `004-stage-progression/u5`와 충돌을 피하려고 아직 기존 모양을 유지한다.

### 달리기

- 코칭 음소거 키, 지도 펼침·당김 손잡이, 음성 말풍선, 목표 도달·종료 확인 화면, GPS 끊김 화면은 지금 동작에 없어 넣지 않았다.
- 남은 값 진행 막대·연속 구간, 구간별 페이스 색, 인터벌 미니 띠·다음 구간은 데이터가 없어 넣지 않았다.
- 인터벌 카드와 메트로놈 제안을 위로 올렸다.
- 메트로놈 키는 켜면 주요색, 끄면 흰 키캡을 쓴다. 시안 주석의 "꺼짐=빨강"과 다르다. 지금 기본이 꺼짐이라 경고처럼 읽히지 않게 했다.

### 설정

- 권한 화면에는 권한 키캡 소품을 넣지 않았다. 그림의 알림 꺼짐 표시가 고정돼 있어 실제 상태와 어긋나기 때문이다.
- 하위 화면에는 `onBack`이 없어 뒤로 키를 넣지 않았다.
- 설정 메인 계정 영역은 일반 행으로 둔다. 아바타·지형·XP 요약 데이터가 없기 때문이다.
- 현재 값 표시와 메인에서 바로 켜는 스위치는 넣지 않았다.
- 삭제 1단계의 "로그아웃만 하기"와 2단계의 "확인했어요" 체크는 넣지 않았다.
- 목표 화면 빈도는 기존 −/+ 조절기를 쓴다. 알림·워치 설정 화면은 없다.

## 시안과 스펙이 다른 점(확인 필요)

- 1단계 목표 시간이 홈에서는 12분, 시작 단계 추천에서는 16분이다. 구현 전에 spec의 목표 시간을 확인하고 두 화면을 맞춘다.
- 시안에는 메트로놈이 기본으로 켜진 표현이 있다. 006 FR-026·028은 케이던스가 떨어질 때 자동으로 켜지도록 정한다. 기본 상태와 자동 켜짐 조건은 spec을 따른다.
- 일부 데모 숫자가 화면마다 다르다. 데모용 수치를 실제 목표·기록의 기본값으로 옮기지 않는다.
- 005 시작 화면: 시안은 달리기 방식을 펼친 상태만 있다. FR-002는 지난 값이 있으면 방식·휴대폰 위치·자동 일시정지를 한 줄 요약으로 접는다. 프로토타입은 두 상태를 모두 만들었다.
- 005 시작 화면: 통증 부위 선택(FR-005·FR-010), 위치 권한 안내 카드(FR-021), 강풍 안내(FR-024)는 시안이 없다. 프로토타입에도 아직 없다.
- 005 시작 화면 GPS 태그: 시안 문구는 "GPS 찾는 중"이고, 프로토타입은 `core:domain`의 `PreRunPhrases`에 등록된 "GPS를 찾는 중이에요"를 쓴다.
- 005 인터벌 구성의 "천천히" 색: 시안은 초록이고 DESIGN.md의 `intervalEasy`는 파랑이다. 프로토타입은 토큰을 따랐다. 007 `IntervalPlanSection`과 같은 내용이라 도입할 때 하나로 합친다.
- 시안 값 중 토큰이 없어 가까운 토큰으로 맞춘 것: 버튼 글자 17sp → `title`(16), 카운트다운 제목 28sp → `display`(32), 카운트다운 숫자 #3D5AFE → `primaryText`다. 세그먼트·안쪽 박스의 안쪽 그림자(inset)는 생략했다.
