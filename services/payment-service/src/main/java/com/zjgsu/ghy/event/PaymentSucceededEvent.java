package com.zjgsu.ghy.event;

public record PaymentSucceededEvent(
        String eventId,
        Long paymentId,
        Long orderId,
        Long userId,
        Double amount,
        String paidAt
) {
}
