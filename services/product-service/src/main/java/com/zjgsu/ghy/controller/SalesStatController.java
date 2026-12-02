package com.zjgsu.ghy.controller;

import com.zjgsu.ghy.service.ProductSalesService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/products")
public class SalesStatController {

    private final ProductSalesService salesService;

    public SalesStatController(ProductSalesService salesService) {
        this.salesService = salesService;
    }

    @GetMapping("/{productId}/sales")
    public Map<String, Object> sales(@PathVariable Long productId) {
        return Map.of(
                "productId", productId,
                "soldQuantity", salesService.soldQuantity(productId)
        );
    }
}
