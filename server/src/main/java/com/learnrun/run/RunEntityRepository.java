package com.learnrun.run;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.lang.Nullable;

public interface RunEntityRepository extends JpaRepository<RunEntity, UUID> {
  @Nullable
  RunEntity findByIdAndUserId(UUID id, UUID userId);

  List<RunEntity> findByUserIdAndIdIn(UUID userId, Collection<UUID> ids);
}
