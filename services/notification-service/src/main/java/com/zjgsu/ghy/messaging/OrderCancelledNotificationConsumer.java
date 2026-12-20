package com.zjgsu.ghy.messaging;

import com.zjgsu.ghy.config.RabbitConfig;
import com.zjgsu.ghy.event.OrderCancelledEvent;
import com.zjgsu.ghy.model.Notification;
import com.zjgsu.ghy.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class OrderCancelledNotificationConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderCancelledNotificationConsumer.class);

    private final NotificationRepository repository;

    public OrderCancelledNotificationConsumer(NotificationRepository repository) {
        this.repository = repository;
    }

    @RabbitListener(queues = RabbitConfig.CANCELLED_QUEUE)
    public void consume(OrderCancelledEvent event) {
        try {
            if (repository.existsByEventId(event.eventId())) {
                log.info("Order cancelled notification ignored as duplicate: eventId={}", event.eventId());
                return;
            }
            Notification notification = new Notification();
            notification.setEventId(event.eventId());
            notification.setUserId(event.userId());
            notification.setOrderId(event.orderId());
            notification.setTitle("订单已取消");
            notification.setContent("订单 #" + event.orderId() + " 已取消，商品库存已回补");
            notification.setRead(false);
            notification.setCreatedAt(Instant.now().toString());
            repository.save(notification);
            log.info("Order cancelled notification created: eventId={}, orderId={}, userId={}",
                    event.eventId(), event.orderId(), event.userId());
        } catch (Exception ex) {
            log.error("Failed to consume OrderCancelled notification: eventId={}, orderId={}",
                    event.eventId(), event.orderId(), ex);
            throw ex;
        }
    }
}
