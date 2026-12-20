package com.zjgsu.ghy.repository;

import com.zjgsu.ghy.model.SalesEventLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SalesEventLogRepository extends JpaRepository<SalesEventLog, String> {
    boolean existsByOrderIdAndEventType(Long orderId, String eventType);
}
