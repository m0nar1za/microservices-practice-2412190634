package com.zjgsu.ghy.model;

import jakarta.persistence.*;

@Entity
@Table(name = "sales_event_log")
public class SalesEventLog {

    @Id
    @Column(name = "event_id", nullable = false)
    private String eventId;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(nullable = false)
    private Integer quantity;

    @Column(name = "consumed_at", nullable = false)
    private String consumedAt;

    @Column(name = "order_id")
    private Long orderId;

    @Column(name = "event_type")
    private String eventType;

    public SalesEventLog() {
    }

    public SalesEventLog(String eventId, Long productId, Integer quantity, String consumedAt) {
        this.eventId = eventId;
        this.productId = productId;
        this.quantity = quantity;
        this.consumedAt = consumedAt;
    }

    public SalesEventLog(String eventId, Long productId, Integer quantity, String consumedAt,
                         Long orderId, String eventType) {
        this.eventId = eventId;
        this.productId = productId;
        this.quantity = quantity;
        this.consumedAt = consumedAt;
        this.orderId = orderId;
        this.eventType = eventType;
    }

    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }

    public Long getProductId() { return productId; }
    public void setProductId(Long productId) { this.productId = productId; }

    public Integer getQuantity() { return quantity; }
    public void setQuantity(Integer quantity) { this.quantity = quantity; }

    public String getConsumedAt() { return consumedAt; }
    public void setConsumedAt(String consumedAt) { this.consumedAt = consumedAt; }

    public Long getOrderId() { return orderId; }
    public void setOrderId(Long orderId) { this.orderId = orderId; }

    public String getEventType() { return eventType; }
    public void setEventType(String eventType) { this.eventType = eventType; }
}
