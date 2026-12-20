package com.zjgsu.ghy.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zjgsu.ghy.event.OrderCancelledEvent;
import com.zjgsu.ghy.event.OrderCreatedEvent;
import com.zjgsu.ghy.model.OutboxEvent;
import com.zjgsu.ghy.repository.OutboxEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class OutboxService {

    private final OutboxEventRepository repository;
    private final ObjectMapper objectMapper;

    public OutboxService(OutboxEventRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void record(OrderCreatedEvent event) {
        record(event.eventId(), event.eventType(), event);
    }

    @Transactional
    public void record(OrderCancelledEvent event) {
        record(event.eventId(), event.eventType(), event);
    }

    private void record(String eventId, String eventType, Object event) {
        OutboxEvent outbox = new OutboxEvent();
        outbox.setEventId(eventId);
        outbox.setEventType(eventType);
        try {
            outbox.setPayload(objectMapper.writeValueAsString(event));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize order event", ex);
        }
        outbox.setStatus("PENDING");
        outbox.setAttempts(0);
        outbox.setCreatedAt(Instant.now().toString());
        repository.save(outbox);
    }
}
