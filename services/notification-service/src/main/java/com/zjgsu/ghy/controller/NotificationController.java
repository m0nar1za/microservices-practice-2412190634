package com.zjgsu.ghy.controller;

import com.zjgsu.ghy.model.Notification;
import com.zjgsu.ghy.repository.NotificationRepository;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationRepository repository;

    public NotificationController(NotificationRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/user/{userId}")
    public List<Notification> userNotifications(
            @PathVariable Long userId,
            @RequestHeader(value = "X-User-Id", required = false) String currentUserId) {
        if (currentUserId != null && !currentUserId.isBlank()
                && !currentUserId.equals(String.valueOf(userId))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "can only read your own notifications");
        }
        return repository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    @PutMapping("/{id}/read")
    public Notification markRead(@PathVariable Long id) {
        Notification notification = repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "notification not found"));
        notification.setRead(true);
        return repository.save(notification);
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "UP", "service", "notification-service");
    }
}
