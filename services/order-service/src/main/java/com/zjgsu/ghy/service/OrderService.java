package com.zjgsu.ghy.service;

import com.zjgsu.ghy.client.ProductGateway;
import com.zjgsu.ghy.dto.ProductDeductResponse;
import com.zjgsu.ghy.event.OrderCreatedEvent;
import com.zjgsu.ghy.exception.InsufficientStockException;
import com.zjgsu.ghy.exception.ProductNotFoundException;
import com.zjgsu.ghy.exception.ProductServiceUnavailableException;
import com.zjgsu.ghy.model.Order;
import com.zjgsu.ghy.repository.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository repository;
    private final ProductGateway productGateway;
    private final OutboxService outboxService;

    @Value("${INSTANCE_ID:order-local}")
    private String instanceId = "order-local";

    @Value("${order.timeout-seconds:1800}")
    private long timeoutSeconds = 1800;

    public OrderService(OrderRepository repository,
                        ProductGateway productGateway,
                        OutboxService outboxService) {
        this.repository = repository;
        this.productGateway = productGateway;
        this.outboxService = outboxService;
    }

    @Transactional
    public Order createOrder(Order order) {
        if (order.getProductId() == null || order.getQuantity() == null || order.getQuantity() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "productId and positive quantity are required");
        }

        try {
            ProductDeductResponse response = productGateway.deduct(
                    order.getProductId(), order.getQuantity());
            order.setProductInstanceId(response.instanceId());
            order.setUnitPrice(response.price());
            order.setTotalAmount(response.price() == null ? 0.0 : response.price() * order.getQuantity());
        } catch (ProductNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
        } catch (InsufficientStockException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Insufficient stock");
        } catch (ProductServiceUnavailableException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Product service unavailable");
        }

        order.setStatus("CREATED");
        order.setCreatedAt(Instant.now().toString());
        order.setPickupCode(String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000)));
        order.setOrderInstanceId(instanceId);
        Order saved = repository.save(order);

        outboxService.record(new OrderCreatedEvent(
                UUID.randomUUID().toString(),
                "ORDER_CREATED",
                saved.getId(),
                saved.getUserId(),
                saved.getProductId(),
                saved.getQuantity(),
                Instant.now().toString()
        ));

        return saved;
    }

    public Order getOrder(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "order not found"));
    }

    @Transactional
    public Order cancelOrder(Long id, Long userId) {
        Order order = getOrder(id);
        if (userId != null && order.getUserId() != null && !userId.equals(order.getUserId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "cannot cancel another user's order");
        }
        if (!"CREATED".equals(order.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "only CREATED orders can be cancelled");
        }
        restoreStock(order);
        order.setStatus("CANCELLED");
        return repository.save(order);
    }

    @Transactional
    public Order pickup(Long id, String pickupCode) {
        Order order = getOrder(id);
        if (!"PAID".equals(order.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "only PAID orders can be picked up");
        }
        if (pickupCode == null || !pickupCode.equals(order.getPickupCode())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "invalid pickup code");
        }
        order.setStatus("PICKED_UP");
        return repository.save(order);
    }

    @Transactional
    public void cancelExpiredOrders() {
        List<Order> orders = repository.findByStatus("CREATED");
        Instant deadline = Instant.now().minusSeconds(timeoutSeconds);
        for (Order order : orders) {
            try {
                if (order.getCreatedAt() == null
                        || Instant.parse(order.getCreatedAt()).isAfter(deadline)) {
                    continue;
                }
                restoreStock(order);
                order.setStatus("CANCELLED");
                repository.save(order);
                log.info("Timeout cancelled order: orderId={}, createdAt={}", order.getId(), order.getCreatedAt());
            } catch (Exception ex) {
                log.error("Failed to cancel expired order: orderId={}", order.getId(), ex);
            }
        }
    }

    private void restoreStock(Order order) {
        try {
            productGateway.restore(order.getProductId(), order.getQuantity());
        } catch (ProductServiceUnavailableException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Product service unavailable, cannot restore stock");
        }
    }
}
