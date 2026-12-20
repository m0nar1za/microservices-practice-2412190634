package com.zjgsu.ghy.event;

public record OrderCancelledEvent(
        String eventId,
        String eventType,
        Long orderId,
        Long userId,
        Long productId,
        Integer quantity,
        String occurredAt
) {
}
