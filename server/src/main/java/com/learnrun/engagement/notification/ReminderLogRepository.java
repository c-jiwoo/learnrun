package com.learnrun.engagement.notification;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ReminderLogRepository
    extends JpaRepository<ReminderLogEntity, ReminderLogEntity.Key> {}
