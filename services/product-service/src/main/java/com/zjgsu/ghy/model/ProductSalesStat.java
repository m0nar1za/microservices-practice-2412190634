package com.zjgsu.ghy.model;

import jakarta.persistence.*;

@Entity
@Table(name = "product_sales_stats",
        uniqueConstraints = @UniqueConstraint(name = "uk_sales_stat_product", columnNames = "product_id"))
public class ProductSalesStat {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "sold_quantity", nullable = false)
    private long soldQuantity;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getProductId() { return productId; }
    public void setProductId(Long productId) { this.productId = productId; }

    public long getSoldQuantity() { return soldQuantity; }
    public void setSoldQuantity(long soldQuantity) { this.soldQuantity = soldQuantity; }
}
