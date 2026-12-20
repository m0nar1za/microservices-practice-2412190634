package com.zjgsu.ghy.messaging;

import com.zjgsu.ghy.config.RabbitConfig;
import com.zjgsu.ghy.event.OrderCancelledEvent;
import com.zjgsu.ghy.service.ProductSalesService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class OrderCancelledConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderCancelledConsumer.class);

    private final ProductSalesService salesService;

    public OrderCancelledConsumer(ProductSalesService salesService) {
        this.salesService = salesService;
    }

    @RabbitListener(queues = RabbitConfig.CANCELLED_QUEUE)
    public void consume(OrderCancelledEvent event) {
        try {
            boolean processed = salesService.handleCancellation(event);
            if (processed) {
                log.info("OrderCancelled consumed: eventId={}, orderId={}, productId={}, quantity={}",
                        event.eventId(), event.orderId(), event.productId(), event.quantity());
            } else {
                log.info("OrderCancelled ignored as duplicate: eventId={}", event.eventId());
            }
        } catch (Exception ex) {
            log.error("Failed to consume OrderCancelled: eventId={}, orderId={}",
                    event.eventId(), event.orderId(), ex);
            throw ex;
        }
    }
}
