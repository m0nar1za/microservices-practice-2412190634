package com.zjgsu.ghy.service;

import com.zjgsu.ghy.config.RabbitConfig;
import com.zjgsu.ghy.event.PaymentSucceededEvent;
import com.zjgsu.ghy.model.Payment;
import com.zjgsu.ghy.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository repository;
    private final RabbitTemplate rabbitTemplate;

    public PaymentService(PaymentRepository repository, RabbitTemplate rabbitTemplate) {
        this.repository = repository;
        this.rabbitTemplate = rabbitTemplate;
    }

    @Transactional
    public Payment create(Long orderId, Long userId, Double amount) {
        if (orderId == null || userId == null || amount == null || amount <= 0) {
            throw new IllegalArgumentException("orderId, userId and positive amount are required");
        }
        Payment payment = new Payment();
        payment.setOrderId(orderId);
        payment.setUserId(userId);
        payment.setAmount(amount);
        payment.setStatus("PENDING");
        payment.setCreatedAt(Instant.now().toString());
        return repository.save(payment);
    }

    @Transactional
    public Payment pay(Long id) {
        Payment payment = repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("payment not found"));
        if ("SUCCESS".equals(payment.getStatus())) {
            return payment;
        }
        payment.setStatus("SUCCESS");
        payment.setPaidAt(Instant.now().toString());
        Payment saved = repository.save(payment);
        try {
            rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.ROUTING_KEY,
                    new PaymentSucceededEvent(UUID.randomUUID().toString(), saved.getId(),
                            saved.getOrderId(), saved.getUserId(), saved.getAmount(), saved.getPaidAt()));
            log.info("PaymentSucceeded published: paymentId={}, orderId={}", saved.getId(), saved.getOrderId());
        } catch (Exception ex) {
            log.error("Failed to publish PaymentSucceeded: paymentId={}, orderId={}",
                    saved.getId(), saved.getOrderId(), ex);
        }
        return saved;
    }
}
