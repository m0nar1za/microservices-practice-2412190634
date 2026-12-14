package com.zjgsu.ghy.controller;

import com.zjgsu.ghy.model.Order;
import com.zjgsu.ghy.service.OrderService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService service;

    @Value("${INSTANCE_ID:order-local}")
    private String instanceId;

    public OrderController(OrderService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<?> create(@RequestBody Order order) {
        try {
            return ResponseEntity.status(HttpStatus.CREATED).body(service.createOrder(order));
        } catch (ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getReason());
        } catch (RuntimeException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(e.getMessage());
        }
    }

    @GetMapping("/instance")
    public Map<String, String> instance() {
        return Map.of("instanceId", instanceId);
    }

    @GetMapping("/{id}")
    public Order get(@PathVariable Long id) {
        return service.getOrder(id);
    }

    @PostMapping("/{id}/cancel")
    public Order cancel(@PathVariable Long id,
                        @RequestHeader(value = "X-User-Id", required = false) Long userId) {
        return service.cancelOrder(id, userId);
    }

    @PostMapping("/{id}/pickup")
    public Order pickup(@PathVariable Long id, @RequestParam String pickupCode) {
        return service.pickup(id, pickupCode);
    }
}
