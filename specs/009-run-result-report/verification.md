# 009 검증 기록

## AI 대기·완료 높이 통일 — S15P31E104-277 (2026-10-28)

- 기준: 브랜치 생성 시점의 `origin/dev`인 `ce747366`. S15P31E104-276과 P7 MR !236은 미병합 상태라 각각의 브랜치에서 독립적으로 검증했다.
- `ResultSectionsTest`: 320dp·280dp 일반 글꼴과 320dp 글꼴 배율 2배에서 WAITING → READY 한 문장 → READY 각 60자 두 문장의 카드 경계와 다음 항목 y 좌표가 같다. EXPIRED는 접힌다. 측정용 예약 내용은 실제 화면에 배치하지 않으며 접근성 문구도 비운다.
- 최종 명령: `:feature:report:ktlintFormat :feature:report:ktlintCheck :feature:report:testDebugUnitTest --tests '*ResultSectionsTest' --tests '*ResultScreenTest' --tests '*ReportPhraseRuleTest' :app:assembleFakeDebug`. 저장소 밖 init script로 ktlint는 변경 Kotlin 파일만 검사했다.
- 결과(09:46 KST): `ResultSectionsTest` 11개, `ResultScreenTest` 15개, `ReportPhraseRuleTest` 4개, 합계 30개 통과. APK 빌드와 변경 파일 ktlintCheck 성공. 첫 컴파일의 `constrainHeight` 확장 import 누락을 보완한 뒤 재실행했다.
- 사용자가 제공한 `Learn Run.zip`의 `결과.png`와 DESIGN.md 토큰을 참고했다. 픽셀 일치·기기 수동 검증·실제 서버 통신·CI는 실행하지 않았다.
- 리뷰 반영(2026-10-28, MR !239): `ResultSectionsTest`를 Robolectric NATIVE 그래픽 모드로 바꿨다. 기본 모드는 글자 폭을 거의 0, 줄 높이를 고정값으로 재서 좁은 화면·큰 글씨 케이스가 실제 줄바꿈과 글꼴 배율을 반영하지 못했다. 280dp·2배 글씨에서 예약 높이는 공백 없는 60자 기준 628px, 2~6자 단어를 띄어 쓴 60자는 468~548px로, 한국어 음절 단위 줄바꿈 때문에 공백 없는 기준이 가장 컸다. 그래서 기준 문장은 그대로 두고, 띄어 쓴 최대 길이 두 문장이 카드 안에 다 들어가는지, 예약 높이를 넘는 내용이 높이를 바꾸지 않고 카드 안에서 마지막 줄까지 스크롤되는지, 글꼴 배율이 바뀌면 다시 재는지를 테스트로 더했다. 최신 dev `9bc4ab33` 병합 뒤 report의 `ResultSectionsTest` 14개·`ResultScreenTest` 15개와 feature:report ktlintCheck가 통과했다. 기기 수동 검증은 하지 않았다.
- 후속: 276·277이 dev에 병합된 뒤 P7에 최신 dev를 합쳐 도움 반응 버튼을 같은 높이 영역 안에 유지하고 T070 통합 검증을 진행한다. 이번 브랜치는 !236의 반응 저장·전송 구현을 중복하지 않는다.
- 같은 dev 기준으로 확장 실행한 ViewModel·011 연동 재검증은 사용자 요청으로 중단했다. 이 확장 실행은 통과로 집계하지 않으며 위 30개 테스트·APK 빌드 결과만 완료 근거로 삼는다.

## T090 미종료 run(버리기 뒤 서버에 시작 영역만 남은 run) 확인 — 2026-10-26

결정 전 임시 동작(로컬만 지우고 서버 시작 영역은 그대로)에서 `endedAt`이 없는 run이 완료 기록으로 보이는지 dev 코드(`fe09fb33`)로 확인했다.

| 경로 | 동작 | 결과 |
| --- | --- | --- |
| 001 `GET /me/runs` | change_log 기반 동기화 피드라 미종료 run도 내려 준다(목록 화면용 API가 아님) | 완료 기록으로 쓰는 곳은 아래 앱 쪽 판단에 달림 |
| 001 `InitialRestore` | 미종료 서버 run도 Room에 넣지만, `endedAt`이 있을 때만 `RunCompleted(SYNC_RESTORE)`를 낸다 | 완료 기록으로 처리하지 않음 |
| 011 기록 목록 | `COMPLETED_RECORDS_QUERY`(`ended_at IS NOT NULL`)로만 읽는다 | 목록에 나오지 않음 |
| 004 판정·009 보고서 보충 | `RunDao` 대상 조회가 `ended_at IS NOT NULL`을 건다 | 판정·보충 대상이 아님 |

- 남는 문제: 다른 기기·재설치 기기의 Room에 미종료 run 행이 계속 남는다. 화면에는 나오지 않지만 정리되지 않는다.
- 결정(001 담당): 서버가 24시간 뒤 만료로 표시하고, 기기는 보낼 행이 없으면 로컬에서 지운다(001 T179·T180, S15P31E104-264). research 15절 참고.
