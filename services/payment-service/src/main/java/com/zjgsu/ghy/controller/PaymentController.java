package com.zjgsu.ghy.controller;

import com.zjgsu.ghy.model.Payment;
import com.zjgsu.ghy.repository.PaymentRepository;
import com.zjgsu.ghy.service.PaymentService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService service;
    private final PaymentRepository repository;

    public PaymentController(PaymentService service, PaymentRepository repository) {
        this.service = service;
        this.repository = repository;
    }

    @PostMapping
    public ResponseEntity<?> create(@RequestBody CreatePaymentRequest request) {
        try {
            Payment payment = service.create(request.orderId(), request.userId(), request.amount());
            return ResponseEntity.status(HttpStatus.CREATED).body(payment);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @PostMapping("/{id}/pay")
    public ResponseEntity<?> pay(@PathVariable Long id) {
        try {
            return ResponseEntity.ok(service.pay(id));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", ex.getMessage()));
        }
    }

    @GetMapping("/order/{orderId}")
    public List<Payment> byOrder(@PathVariable Long orderId) {
        return repository.findByOrderId(orderId);
    }

    public record CreatePaymentRequest(Long orderId, Long userId, Double amount) {
    }
}
