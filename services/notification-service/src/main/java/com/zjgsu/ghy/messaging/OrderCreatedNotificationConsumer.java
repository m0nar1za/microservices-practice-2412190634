package com.zjgsu.ghy.messaging;

import com.zjgsu.ghy.config.RabbitConfig;
import com.zjgsu.ghy.event.OrderCreatedEvent;
import com.zjgsu.ghy.model.Notification;
import com.zjgsu.ghy.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class OrderCreatedNotificationConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderCreatedNotificationConsumer.class);

    private final NotificationRepository repository;

    public OrderCreatedNotificationConsumer(NotificationRepository repository) {
        this.repository = repository;
    }

    @RabbitListener(queues = RabbitConfig.QUEUE)
    public void consume(OrderCreatedEvent event) {
        try {
            if (repository.existsByEventId(event.eventId())) {
                log.info("Order notification ignored as duplicate: eventId={}", event.eventId());
                return;
            }
            Notification notification = new Notification();
            notification.setEventId(event.eventId());
            notification.setUserId(event.userId());
            notification.setOrderId(event.orderId());
            notification.setTitle("订单创建成功");
            notification.setContent("订单 #" + event.orderId() + " 已创建，商品数量：" + event.quantity());
            notification.setRead(false);
            notification.setCreatedAt(Instant.now().toString());
            repository.save(notification);
            log.info("Order notification created: eventId={}, orderId={}, userId={}",
                    event.eventId(), event.orderId(), event.userId());
        } catch (Exception ex) {
            log.error("Failed to consume notification event: eventId={}, orderId={}",
                    event.eventId(), event.orderId(), ex);
            throw ex;
        }
    }
}
