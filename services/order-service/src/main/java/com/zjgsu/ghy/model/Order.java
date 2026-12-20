package com.zjgsu.ghy.model;

import jakarta.persistence.*;

@Entity
@Table(name = "orders")
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long userId;
    private Long productId;
    private Integer quantity;

    private String status;
    private Double unitPrice;
    private Double totalAmount;
    private String createdAt;

    @Column(name = "deleted")
    private Boolean deleted = false;

    @Transient
    private String productInstanceId;

    @Transient
    private String orderInstanceId;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public Long getProductId() { return productId; }
    public void setProductId(Long productId) { this.productId = productId; }
    public Integer getQuantity() { return quantity; }
    public void setQuantity(Integer quantity) { this.quantity = quantity; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Double getUnitPrice() { return unitPrice; }
    public void setUnitPrice(Double unitPrice) { this.unitPrice = unitPrice; }
    public Double getTotalAmount() { return totalAmount; }
    public void setTotalAmount(Double totalAmount) { this.totalAmount = totalAmount; }
    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
    public Boolean getDeleted() { return deleted; }
    public void setDeleted(Boolean deleted) { this.deleted = deleted; }
    public String getProductInstanceId() { return productInstanceId; }
    public void setProductInstanceId(String productInstanceId) { this.productInstanceId = productInstanceId; }
    public String getOrderInstanceId() { return orderInstanceId; }
    public void setOrderInstanceId(String orderInstanceId) { this.orderInstanceId = orderInstanceId; }
}
