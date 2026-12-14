package com.zjgsu.ghy.messaging;

import com.zjgsu.ghy.service.OrderService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class OrderTimeoutScheduler {

    private final OrderService orderService;

    public OrderTimeoutScheduler(OrderService orderService) {
        this.orderService = orderService;
    }

    @Scheduled(fixedDelayString = "${order.timeout-check-ms:60000}")
    public void cancelExpiredOrders() {
        orderService.cancelExpiredOrders();
    }
}
