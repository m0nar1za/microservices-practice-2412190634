package com.zjgsu.ghy.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zjgsu.ghy.config.RabbitConfig;
import com.zjgsu.ghy.event.OrderCancelledEvent;
import com.zjgsu.ghy.event.OrderCreatedEvent;
import com.zjgsu.ghy.model.OutboxEvent;
import com.zjgsu.ghy.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxEventRepository repository;
    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;

    public OutboxPublisher(OutboxEventRepository repository,
                           RabbitTemplate rabbitTemplate,
                           ObjectMapper objectMapper) {
        this.repository = repository;
        this.rabbitTemplate = rabbitTemplate;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelayString = "${outbox.publish-interval-ms:3000}")
    @Transactional
    public void publishPending() {
        List<OutboxEvent> pending = repository.findTop20ByStatusOrderByIdAsc("PENDING");
        for (OutboxEvent outbox : pending) {
            try {
                publish(outbox);
                outbox.setStatus("PUBLISHED");
                outbox.setPublishedAt(Instant.now().toString());
            } catch (Exception ex) {
                outbox.setAttempts(outbox.getAttempts() + 1);
                if (outbox.getAttempts() >= 5) {
                    outbox.setStatus("FAILED");
                }
                log.error("Failed to publish outbox event: eventId={}, eventType={}, attempts={}",
                        outbox.getEventId(), outbox.getEventType(), outbox.getAttempts(), ex);
            }
            repository.save(outbox);
        }
    }

    private void publish(OutboxEvent outbox) throws Exception {
        if ("ORDER_CREATED".equals(outbox.getEventType())) {
            OrderCreatedEvent event = objectMapper.readValue(outbox.getPayload(), OrderCreatedEvent.class);
            rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.ROUTING_KEY, event);
            log.info("OrderCreated published: eventId={}, orderId={}",
                    event.eventId(), event.orderId());
            return;
        }
        if ("ORDER_CANCELLED".equals(outbox.getEventType())) {
            OrderCancelledEvent event = objectMapper.readValue(outbox.getPayload(), OrderCancelledEvent.class);
            rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.CANCELLED_ROUTING_KEY, event);
            log.info("OrderCancelled published: eventId={}, orderId={}",
                    event.eventId(), event.orderId());
            return;
        }
        throw new IllegalArgumentException("Unsupported outbox event type: " + outbox.getEventType());
    }
}
