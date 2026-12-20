package com.zjgsu.ghy.service;

import com.zjgsu.ghy.event.OrderCancelledEvent;
import com.zjgsu.ghy.event.OrderCreatedEvent;
import com.zjgsu.ghy.model.ProductSalesStat;
import com.zjgsu.ghy.model.SalesEventLog;
import com.zjgsu.ghy.repository.ProductRepository;
import com.zjgsu.ghy.repository.ProductSalesStatRepository;
import com.zjgsu.ghy.repository.SalesEventLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class ProductSalesService {

    private static final String ORDER_CREATED = "ORDER_CREATED";
    private static final String ORDER_CANCELLED = "ORDER_CANCELLED";

    private final ProductRepository productRepository;
    private final ProductSalesStatRepository salesStatRepository;
    private final SalesEventLogRepository eventLogRepository;

    public ProductSalesService(ProductRepository productRepository,
                               ProductSalesStatRepository salesStatRepository,
                               SalesEventLogRepository eventLogRepository) {
        this.productRepository = productRepository;
        this.salesStatRepository = salesStatRepository;
        this.eventLogRepository = eventLogRepository;
    }

    @Transactional
    public boolean handle(OrderCreatedEvent event) {
        validate(event.eventId(), event.productId(), event.quantity());
        // 同一商品的销量事件串行处理，避免 OrderCreated / OrderCancelled 并发读写销量。
        productRepository.findByIdForUpdate(event.productId());
        if (eventLogRepository.existsById(event.eventId())) {
            return false;
        }
        if (event.orderId() != null
                && eventLogRepository.existsByOrderIdAndEventType(event.orderId(), ORDER_CANCELLED)) {
            // 取消事件先到：创建事件只记录，不再增加销量，避免乱序后销量虚增。
            eventLogRepository.save(new SalesEventLog(
                    event.eventId(), event.productId(), event.quantity(),
                    Instant.now().toString(), event.orderId(), event.eventType()));
            return true;
        }

        ProductSalesStat stat = salesStatRepository.findByProductId(event.productId())
                .orElseGet(() -> {
                    ProductSalesStat created = new ProductSalesStat();
                    created.setProductId(event.productId());
                    created.setSoldQuantity(0);
                    return created;
                });
        stat.setSoldQuantity(stat.getSoldQuantity() + event.quantity());
        salesStatRepository.save(stat);
        eventLogRepository.save(new SalesEventLog(
                event.eventId(), event.productId(), event.quantity(), Instant.now().toString(),
                event.orderId(), event.eventType()));
        return true;
    }

    @Transactional
    public boolean handleCancellation(OrderCancelledEvent event) {
        validate(event.eventId(), event.productId(), event.quantity());
        productRepository.findByIdForUpdate(event.productId());
        if (eventLogRepository.existsById(event.eventId())) {
            return false;
        }

        if (event.orderId() != null
                && eventLogRepository.existsByOrderIdAndEventType(event.orderId(), ORDER_CREATED)) {
            salesStatRepository.findByProductId(event.productId()).ifPresent(stat -> {
                stat.setSoldQuantity(Math.max(0L, stat.getSoldQuantity() - event.quantity()));
                salesStatRepository.save(stat);
            });
        }
        eventLogRepository.save(new SalesEventLog(
                event.eventId(), event.productId(), event.quantity(), Instant.now().toString(),
                event.orderId(), event.eventType()));
        return true;
    }

    private void validate(String eventId, Long productId, Integer quantity) {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId is required");
        }
        if (productId == null || quantity == null || quantity <= 0) {
            throw new IllegalArgumentException("productId and positive quantity are required");
        }
    }

    public long soldQuantity(Long productId) {
        return salesStatRepository.findByProductId(productId)
                .map(ProductSalesStat::getSoldQuantity)
                .orElse(0L);
    }
}
