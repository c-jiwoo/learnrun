package com.learnrun.stage.rule;

import com.learnrun.stage.ladder.StageLadderCreate.AppliedProfileGoal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;
import lombok.SneakyThrows;

/** Android LadderIds의 namespace와 이름을 그대로 쓴다. */
public final class StageIds {
  private static final UUID NAMESPACE =
      v5(UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8"), "learnrun-stage-ladder");

  private StageIds() {}

  public static UUID ladder(UUID user, UUID basis) {
    return v5(NAMESPACE, user + ":" + basis);
  }

  public static UUID profileChange(UUID previous, AppliedProfileGoal profile) {
    var g = profile.goal();
    return v5(
        NAMESPACE,
        "profile-change-v1:"
            + previous
            + ":"
            + profile.axis()
            + ":"
            + (g == null ? "goal:null" : "goal:present")
            + ":"
            + (g == null ? null : g.durationMs())
            + ":"
            + (g == null || g.distanceMeters() == null
                ? null
                : Double.doubleToLongBits(g.distanceMeters()))
            + ":"
            + (g == null ? null : g.targetTimeMs())
            + ":"
            + (profile.targetDistanceMeters() == null
                ? null
                : Double.doubleToLongBits(profile.targetDistanceMeters())));
  }

  @SneakyThrows
  private static UUID v5(UUID namespace, String name) {
    var digest = MessageDigest.getInstance("SHA-1");
    digest.update(
        ByteBuffer.allocate(16)
            .putLong(namespace.getMostSignificantBits())
            .putLong(namespace.getLeastSignificantBits())
            .array());
    byte[] hash = digest.digest(name.getBytes(StandardCharsets.UTF_8));
    hash[6] = (byte) ((hash[6] & 15) | 0x50);
    hash[8] = (byte) ((hash[8] & 63) | 0x80);
    var bytes = ByteBuffer.wrap(hash);
    return new UUID(bytes.getLong(), bytes.getLong());
  }
}
