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

    public SalesEventLog() {
    }

    public SalesEventLog(String eventId, Long productId, Integer quantity, String consumedAt) {
        this.eventId = eventId;
        this.productId = productId;
        this.quantity = quantity;
        this.consumedAt = consumedAt;
    }

    public String getEventId() { return eventId; }
    public void setEventId(String eventId) { this.eventId = eventId; }

    public Long getProductId() { return productId; }
    public void setProductId(Long productId) { this.productId = productId; }

    public Integer getQuantity() { return quantity; }
    public void setQuantity(Integer quantity) { this.quantity = quantity; }

    public String getConsumedAt() { return consumedAt; }
    public void setConsumedAt(String consumedAt) { this.consumedAt = consumedAt; }
}
