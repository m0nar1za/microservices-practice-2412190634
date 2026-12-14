package com.zjgsu.ghy.controller;

import com.zjgsu.ghy.model.CartItem;
import com.zjgsu.ghy.repository.CartItemRepository;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/cart")
public class CartController {

    private final CartItemRepository repository;

    public CartController(CartItemRepository repository) {
        this.repository = repository;
    }

    @PostMapping
    public CartItem add(@RequestBody AddCartRequest request) {
        if (request.userId() == null || request.productId() == null
                || request.quantity() == null || request.quantity() <= 0) {
            throw new IllegalArgumentException("userId, productId and positive quantity are required");
        }
        CartItem item = repository.findByUserIdAndProductId(request.userId(), request.productId())
                .orElseGet(() -> {
                    CartItem created = new CartItem();
                    created.setUserId(request.userId());
                    created.setProductId(request.productId());
                    created.setQuantity(0);
                    return created;
                });
        item.setQuantity(item.getQuantity() + request.quantity());
        return repository.save(item);
    }

    @GetMapping("/user/{userId}")
    public List<CartItem> list(@PathVariable Long userId) {
        return repository.findByUserIdOrderByIdAsc(userId);
    }

    @PutMapping("/{id}")
    public CartItem update(@PathVariable Long id, @RequestParam Integer quantity) {
        if (quantity == null || quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
        CartItem item = repository.findById(id).orElseThrow();
        item.setQuantity(quantity);
        return repository.save(item);
    }

    @DeleteMapping("/{id}")
    public Map<String, String> delete(@PathVariable Long id) {
        repository.deleteById(id);
        return Map.of("status", "deleted");
    }

    public record AddCartRequest(Long userId, Long productId, Integer quantity) {
    }
}
