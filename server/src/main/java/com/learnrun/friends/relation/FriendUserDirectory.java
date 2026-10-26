package com.learnrun.friends.relation;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 친구 기능이 보는 사용자 정보. {@code status = 'ACTIVE'}인 계정만 돌려주므로 삭제 대기 계정은 친구 목록·요청·알림 어디에도 나오지
 * 않는다(research R11). 닉네임은 조회 시점 값이다(spec Edge Cases 닉네임 변경).
 */
@Component
@RequiredArgsConstructor
public class FriendUserDirectory {
  private final JdbcTemplate jdbc;

  /**
   * @param accountHint 012 FCM 메시지에서 받는 기기가 로그인 계정을 대조하는 값(001 계약 1.1.0)
   */
  public record FriendUser(UUID id, String nickname, String accountHint) {}

  public Optional<FriendUser> findActive(UUID userId) {
    return jdbc
        .query(
            "SELECT id, nickname, account_hint FROM users WHERE id = ? AND status = 'ACTIVE'",
            (rs, rowNum) ->
                new FriendUser(
                    rs.getObject("id", UUID.class),
                    rs.getString("nickname"),
                    rs.getString("account_hint")),
            userId)
        .stream()
        .findFirst();
  }

  /** 여러 사용자를 한 번에 찾는다. ACTIVE가 아닌 id는 결과에 없다. */
  public Map<UUID, FriendUser> findActive(Collection<UUID> userIds) {
    if (userIds.isEmpty()) {
      return Map.of();
    }
    List<FriendUser> users =
        new NamedParameterJdbcTemplate(jdbc)
            .query(
                "SELECT id, nickname, account_hint FROM users WHERE id IN (:ids) AND status = 'ACTIVE'",
                new MapSqlParameterSource("ids", userIds),
                (rs, rowNum) ->
                    new FriendUser(
                        rs.getObject("id", UUID.class),
                        rs.getString("nickname"),
                        rs.getString("account_hint")));
    return users.stream().collect(Collectors.toMap(FriendUser::id, Function.identity()));
  }
}
