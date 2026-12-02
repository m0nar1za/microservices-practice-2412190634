package com.zjgsu.ghy.messaging;

import com.zjgsu.ghy.config.RabbitConfig;
import com.zjgsu.ghy.event.OrderCreatedEvent;
import com.zjgsu.ghy.service.ProductSalesService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class OrderCreatedConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderCreatedConsumer.class);

    private final ProductSalesService salesService;

    public OrderCreatedConsumer(ProductSalesService salesService) {
        this.salesService = salesService;
    }

    @RabbitListener(queues = RabbitConfig.QUEUE)
    public void consume(OrderCreatedEvent event) {
        try {
            boolean processed = salesService.handle(event);
            if (processed) {
                log.info("OrderCreated consumed: eventId={}, orderId={}, productId={}, quantity={}",
                        event.eventId(), event.orderId(), event.productId(), event.quantity());
            } else {
                log.info("OrderCreated ignored as duplicate: eventId={}", event.eventId());
            }
        } catch (Exception ex) {
            // 交给 Spring AMQP 的 retry 配置重试；超过次数后拒绝消息并记录错误。
            log.error("Failed to consume OrderCreated: eventId={}, orderId={}",
                    event.eventId(), event.orderId(), ex);
            throw ex;
        }
    }
}
