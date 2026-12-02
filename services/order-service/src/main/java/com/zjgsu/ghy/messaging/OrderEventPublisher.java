package com.zjgsu.ghy.messaging;

import com.zjgsu.ghy.config.RabbitConfig;
import com.zjgsu.ghy.event.OrderCreatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class OrderEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(OrderEventPublisher.class);

    private final RabbitTemplate rabbitTemplate;

    public OrderEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void publish(OrderCreatedEvent event) {
        try {
            rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.ROUTING_KEY, event);
            log.info("OrderCreated published: eventId={}, orderId={}, productId={}, quantity={}",
                    event.eventId(), event.orderId(), event.productId(), event.quantity());
        } catch (Exception ex) {
            // 订单已经提交，消息发送失败只记录错误；生产环境应配合本地消息表/重试任务补偿。
            log.error("Failed to publish OrderCreated event: eventId={}, orderId={}",
                    event.eventId(), event.orderId(), ex);
        }
    }
}
