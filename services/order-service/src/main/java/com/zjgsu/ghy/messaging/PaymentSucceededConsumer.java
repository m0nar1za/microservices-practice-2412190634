package com.zjgsu.ghy.messaging;

import com.zjgsu.ghy.config.RabbitConfig;
import com.zjgsu.ghy.event.PaymentSucceededEvent;
import com.zjgsu.ghy.model.Order;
import com.zjgsu.ghy.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class PaymentSucceededConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentSucceededConsumer.class);

    private final OrderRepository repository;

    public PaymentSucceededConsumer(OrderRepository repository) {
        this.repository = repository;
    }

    @RabbitListener(queues = RabbitConfig.PAYMENT_QUEUE)
    @Transactional
    public void consume(PaymentSucceededEvent event) {
        Order order = repository.findByIdForUpdate(event.orderId()).orElse(null);
        if (order == null || Boolean.TRUE.equals(order.getDeleted())) {
            log.error("PaymentSucceeded received but order not found: orderId={}, paymentId={}",
                    event.orderId(), event.paymentId());
            return;
        }
        if (!"CREATED".equals(order.getStatus())) {
            log.info("PaymentSucceeded ignored because order status is {}: orderId={}",
                    order.getStatus(), event.orderId());
            return;
        }
        order.setStatus("PAID");
        repository.save(order);
        log.info("Order marked PAID: orderId={}, paymentId={}, amount={}",
                event.orderId(), event.paymentId(), event.amount());
    }
}
