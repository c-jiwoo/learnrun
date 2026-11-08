-- 학습용 기록의 여정 구분 키 대응표(011 data-model 9절 PseudonymJourneyLink).
-- journey_ref_key는 run의 source_ref_key처럼 무작위 UUID라 원본 journey_id와 계산 관계가 없다.
-- 같은 가명 키 안 같은 여정은 같은 키를 쓰고, 재동의로 가명 키가 바뀌면 새 행이 생긴다.
-- 가명 링크가 지워지면(철회·탈퇴) run 링크와 함께 지워진다.
CREATE TABLE training_link.pseudonym_journey_links (
    pseudonym_link_id uuid NOT NULL REFERENCES training_link.pseudonym_links(id) ON DELETE CASCADE,
    journey_id uuid NOT NULL,
    journey_ref_key uuid NOT NULL UNIQUE,
    created_at timestamptz NOT NULL,
    PRIMARY KEY (pseudonym_link_id, journey_id)
);

-- V32의 GRANT는 그때 있던 표에만 적용되므로 새 표에 다시 준다. 학습 파이프라인 role은 training_link를 볼 수 없다.
REVOKE ALL ON training_link.pseudonym_journey_links FROM PUBLIC;
GRANT SELECT, INSERT, UPDATE, DELETE ON training_link.pseudonym_journey_links TO learnrun_training_api;
