-- 001 프로필의 워치 연결 이력(watchConnected)을 지운다(S15P31E104-622). 앱은 연결·해제 상태를 기기에만 두고 더는 PATCH하지 않는다.
-- 구버전 앱이 보내는 watchConnected는 ProfileService가 받아서 버리고, 응답에는 계약의 읽기용(deprecated) 필드로 항상 false를 넣는다.
ALTER TABLE user_profiles DROP COLUMN watch_connected;
