# DB 덤프

- 파일: `learnrun_dump.sql` (PostgreSQL 16, 2026-11-18 11:38 KST 기준 dev 서버)
- 1부는 전체 스키마(56개 테이블, `public`·`training`·`training_link` 스키마), 2부는 기준 데이터입니다.
- 기준 데이터: `flyway_schema_history`, `consent_documents`(약관·동의 문서), `feedback_settings`, `feedback_settings_history`
- 사용자·러닝 기록·동의 기록·푸시 토큰처럼 실제 사용자 개인정보가 담긴 테이블은 스키마만 넣고 데이터는 뺐습니다(외부 QA 참가자 데이터 보호).
- 서버를 처음 띄우면 Flyway가 `server/src/main/resources/db/migration`으로 같은 스키마를 만들기 때문에, 새 환경에서는 덤프 없이 서버 기동만으로도 DB가 준비됩니다.

## 복원

```bash
createdb -U <DB_USER> learnrun
psql -U <DB_USER> -d learnrun -f learnrun_dump.sql
```
