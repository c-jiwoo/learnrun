-- 맞바람 구간(006 FR-035 HEADWIND) 저장을 지운다(S15P31E104-622). 저장한 구간을 읽는 곳은 결과 지표 그래프의 배경 띠뿐이었고,
-- 이동 시간·거리·판정에는 쓰이지 않는다. 달리는 중 맞바람 음성 안내와 날씨는 그대로다.
-- 서버는 받은 HEADWIND 구간을 Tracking에서 버리고, 맞바람 전용 키(headingDegrees·headwindMps·announced)는 읽지 않고 응답에 고정값으로만 넣는다.
-- 이미 저장된 tracking에서도 HEADWIND 구간과 세 키를 지운다. 다른 구간의 순서·seq·시각은 그대로 둔다.
UPDATE runs
SET tracking = jsonb_set(
        tracking,
        '{segments}',
        (
            SELECT COALESCE(
                       jsonb_agg(segment - 'headingDegrees' - 'headwindMps' - 'announced' ORDER BY ord),
                       '[]'::jsonb)
            FROM jsonb_array_elements(tracking -> 'segments') WITH ORDINALITY AS s(segment, ord)
            WHERE segment ->> 'kind' IS DISTINCT FROM 'HEADWIND'
        ))
WHERE tracking IS NOT NULL
  AND jsonb_typeof(tracking -> 'segments') = 'array'
  AND jsonb_array_length(tracking -> 'segments') > 0;
