package com.zjgsu.ghy.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RefreshScope
@RequestMapping("/api/orders/config")
public class OrderConfigController {

    @Value("${grocery.common.env:unknown}")
    private String environment;

    @Value("${grocery.order.max-quantity:5}")
    private int maxQuantity;

    @Value("${grocery.order.enabled:true}")
    private boolean orderEnabled;

    @GetMapping
    public Map<String, Object> config() {
        return Map.of(
                "environment", environment,
                "maxQuantity", maxQuantity,
                "orderEnabled", orderEnabled
        );
    }
}
