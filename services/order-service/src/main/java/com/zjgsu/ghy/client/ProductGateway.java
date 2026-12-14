package com.zjgsu.ghy.client;

import com.zjgsu.ghy.dto.ProductDeductResponse;
import com.zjgsu.ghy.exception.InsufficientStockException;
import com.zjgsu.ghy.exception.ProductNotFoundException;
import com.zjgsu.ghy.exception.ProductServiceUnavailableException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.stereotype.Service;

@Service
public class ProductGateway {

    private final ProductClient productClient;

    public ProductGateway(ProductClient productClient) {
        this.productClient = productClient;
    }

    @CircuitBreaker(name = "productService", fallbackMethod = "deductFallback")
    public ProductDeductResponse deduct(Long productId, Integer quantity) {
        return productClient.deduct(productId, quantity);
    }

    public ProductDeductResponse restore(Long productId, Integer quantity) {
        return productClient.restore(productId, quantity);
    }

    private ProductDeductResponse deductFallback(Long productId, Integer quantity, Throwable ex) {
        if (ex instanceof ProductNotFoundException notFound) {
            throw notFound;
        }
        if (ex instanceof InsufficientStockException insufficientStock) {
            throw insufficientStock;
        }
        throw new ProductServiceUnavailableException("Product service circuit open: " + ex.getMessage());
    }
}
