package com.zjgsu.ghy.repository;

import com.zjgsu.ghy.model.Notification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    boolean existsByEventId(String eventId);
    List<Notification> findByUserIdOrderByCreatedAtDesc(Long userId);
}
