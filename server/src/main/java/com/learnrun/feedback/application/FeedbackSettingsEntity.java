package com.learnrun.feedback.application;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.lang.Nullable;

/** {@code feedback_settings} 단일 행(V24, data-model 5절). 운영자가 생성을 잠시 끄면 새 요청은 PAUSED로 끝난다(FR-017). */
@Entity
@Table(name = "feedback_settings")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FeedbackSettingsEntity {
  /** 단일 행 키. 항상 true다. */
  public static final boolean SINGLETON = true;

  @Id private boolean singleton = SINGLETON;

  @Column(name = "generation_enabled", nullable = false)
  private boolean generationEnabled;

  @Column(name = "changed_at", nullable = false)
  private Instant changedAt;

  /** 운영자 subject hash 또는 system·migration. */
  @Column(name = "changed_by", nullable = false)
  private String changedBy;

  @Nullable private String reason;
}
