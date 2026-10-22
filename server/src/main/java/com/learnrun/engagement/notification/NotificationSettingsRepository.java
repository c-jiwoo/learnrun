package com.learnrun.engagement.notification;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationSettingsRepository
    extends JpaRepository<NotificationSettingsEntity, UUID> {}
