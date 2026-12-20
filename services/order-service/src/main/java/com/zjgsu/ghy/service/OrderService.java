package com.zjgsu.ghy.service;

import com.zjgsu.ghy.client.ProductGateway;
import com.zjgsu.ghy.dto.ProductDeductResponse;
import com.zjgsu.ghy.event.OrderCancelledEvent;
import com.zjgsu.ghy.event.OrderCreatedEvent;
import com.zjgsu.ghy.exception.InsufficientStockException;
import com.zjgsu.ghy.exception.ProductNotFoundException;
import com.zjgsu.ghy.exception.ProductServiceUnavailableException;
import com.zjgsu.ghy.model.Order;
import com.zjgsu.ghy.repository.OrderRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.UUID;

@Service
public class OrderService {

    private final OrderRepository repository;
    private final ProductGateway productGateway;
    private final OutboxService outboxService;

    @Value("${INSTANCE_ID:order-local}")
    private String instanceId = "order-local";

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
        order.setDeleted(false);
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

    @Transactional
    public Order cancelOrder(Long id, Long userId) {
        Order order = repository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "order not found"));
        if (Boolean.TRUE.equals(order.getDeleted())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "order not found");
        }
        if (userId != null && order.getUserId() != null && !userId.equals(order.getUserId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "cannot cancel another user's order");
        }
        if (!"CREATED".equals(order.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "only unpaid CREATED orders can be cancelled");
        }

        try {
            // 先回补库存，再保存取消状态；库存服务失败时本地事务不会提交。
            productGateway.restore(order.getProductId(), order.getQuantity());
        } catch (ProductServiceUnavailableException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Product service unavailable");
        } catch (ProductNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
        }

        order.setStatus("CANCELLED");
        order.setDeleted(true);
        Order saved = repository.save(order);
        outboxService.record(new OrderCancelledEvent(
                UUID.randomUUID().toString(),
                "ORDER_CANCELLED",
                saved.getId(),
                saved.getUserId(),
                saved.getProductId(),
                saved.getQuantity(),
                Instant.now().toString()
        ));
        return saved;
    }

    public Order getOrder(Long id) {
        Order order = repository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "order not found"));
        if (Boolean.TRUE.equals(order.getDeleted())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "order not found");
        }
        return order;
    }
}
